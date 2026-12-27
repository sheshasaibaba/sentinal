package com.sentinel.app.core.blocker.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.admin.FocusDeviceAdminReceiver
import com.sentinel.app.core.blocker.domain.BinaryDomainHashIndex
import com.sentinel.app.core.blocker.domain.CompiledDomainRules
import com.sentinel.app.core.blocker.domain.DomainMatcher
import com.sentinel.app.core.blocker.usage.DailyUsageTracker
import com.sentinel.app.core.blocker.watchdog.WatchdogNotifier
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.rewire.PolicyEvaluator
import com.sentinel.app.core.data.rewire.RewireState
import java.time.LocalTime
import com.sentinel.app.core.data.repository.DefaultBlockRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Battery-optimized, event-driven AccessibilityService:
 * - Zero polling: when a timed app enters the foreground, computes its exact remaining daily
 *   budget once and sleeps until expiration (cancelled immediately on app exit or SCREEN_OFF).
 * - Events are filtered in code (not via a static package whitelist) so keyword-matched blocked
 *   apps are never missed; irrelevant packages return in O(1) before any tree traversal.
 * - Browsers inspect ONLY their 1–3 scoped URL-bar view IDs (no full-page DFS fallback).
 * - Uses the event's own window (event.source) so split-screen / PiP inspect the right app.
 */
class BlockerAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val compiledDomainsRef = AtomicReference<CompiledDomainRules>(
        CompiledDomainRules.EMPTY,
    )
    private val blockedKeywordsRef = AtomicReference<Set<String>>(emptySet())
    private val appLimitsRef = AtomicReference<Map<String, AppLimit>>(emptyMap())
    private val settingsRef = AtomicReference<FocusShieldSettings>(
        BlockerRuntimeBridge.latestSettings.get() ?: FocusShieldSettings(),
    )
    private val detectedBrowsersRef = AtomicReference<Set<String>>(emptySet())

    private val lastBlockTimestampMs = AtomicLong(0L)
    @Volatile
    private var lastBlockedPackage: String? = null

    @Volatile
    private var activeRewirePackage: String? = null

    private val lastRewireGateTimestampMs = AtomicLong(0L)
    private val lastBackNotifyTimestampMs = AtomicLong(0L)
    private val lastBlockLogTimestampMs = AtomicLong(0L)
    private val lastContentScanMs = AtomicLong(0L)
    private val lastSettingsContentScanMs = AtomicLong(0L)
    @Volatile
    private var lastSettingsClassName: String? = null
    @Volatile
    private var lastSettingsMentionedSentinel: Boolean = false
    private var reassertJob: Job? = null
    private var usageWatchJob: Job? = null
    @Volatile
    private var watchedPackage: String? = null
    private var receiverRegistered = false
    private var packageReceiverRegistered = false

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) stopUsageWatch()
        }
    }

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshDetectedBrowsers()
        }
    }

    private fun refreshDetectedBrowsers() {
        serviceScope.launch(Dispatchers.IO) {
            detectedBrowsersRef.set(InstalledBrowserDetector.detectInstalledBrowserPackages(applicationContext))
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        BlockerRuntimeBridge.setAccessibilityRunning(true)
        // Hydrate immediately from AppContainer's cached snapshot if available to avoid fail-open gap.
        BlockerRuntimeBridge.latestSettings.get()?.let { settingsRef.set(it) }
        val isAdminActive = WatchdogNotifier.isDeviceAdminActive(applicationContext)
        BlockerRuntimeBridge.cachedDeviceAdminActive = isAdminActive
        BlockerRuntimeBridge.isDeviceAdminLocked = {
            val s = settingsRef.get()
            s.isStrictAntiTamperEnforced() ||
                (s.hasCredentialsConfigured && !s.isInTemporaryUnlockWindow() && isDeviceAdminActiveCached())
        }
        if (isAdminActive) {
            WatchdogNotifier.cancelProtectionAlert(applicationContext)
        }

        receiverRegistered = runCatching {
            ContextCompat.registerReceiver(
                this,
                screenOffReceiver,
                IntentFilter(Intent.ACTION_SCREEN_OFF),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        packageReceiverRegistered = runCatching {
            val pkgFilter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(
                this,
                packageChangeReceiver,
                pkgFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }.isSuccess
        refreshDetectedBrowsers()

        val blocklistRepo = BlockerRuntimeBridge.blocklistRepository
        val settingsRepo = BlockerRuntimeBridge.settingsRepository

        if (blocklistRepo != null && settingsRepo != null) {
            // Memory-map the 937k adult hash index once on IO and compile user domains off the main
            // thread whenever either changes, keeping hot-path accessibility lookups allocation-free.
            serviceScope.launch(Dispatchers.IO) {
                val adultHashIndex = BinaryDomainHashIndex.loadFromAssets(applicationContext)
                combine(
                    blocklistRepo.observeEnabledDomainPatterns(),
                    settingsRepo.settings,
                ) { userDomains, settings ->
                    when {
                        settings.isAdultContentBlockEnabled && adultHashIndex != null ->
                            DomainMatcher.compile(userDomains, adultIndex = adultHashIndex)
                        settings.isAdultContentBlockEnabled ->
                            DomainMatcher.compile(userDomains + DefaultBlockRules.adultDomains)
                        else -> DomainMatcher.compile(userDomains)
                    }
                }.collectLatest { compiledDomainsRef.set(it) }
            }
        } else if (blocklistRepo != null) {
            serviceScope.launch(Dispatchers.IO) {
                val adultHashIndex = BinaryDomainHashIndex.loadFromAssets(applicationContext)
                blocklistRepo.observeEnabledDomainPatterns().collectLatest { userDomains ->
                    compiledDomainsRef.set(
                        if (adultHashIndex != null) {
                            DomainMatcher.compile(userDomains, adultIndex = adultHashIndex)
                        } else {
                            DomainMatcher.compile(userDomains + DefaultBlockRules.adultDomains)
                        },
                    )
                }
            }
        }

        blocklistRepo?.let { repo ->
            serviceScope.launch {
                repo.observeEnabledKeywords().collectLatest { blockedKeywordsRef.set(it) }
            }
            serviceScope.launch {
                repo.observeAppLimits().collectLatest { limits ->
                    appLimitsRef.set(limits.associateBy { it.packageName })
                }
            }
        }

        settingsRepo?.let { repo ->
            serviceScope.launch {
                repo.settings.collectLatest { settings ->
                    settingsRef.set(settings)
                    BlockerRuntimeBridge.latestSettings.set(settings)
                    FocusDeviceAdminReceiver.syncDeviceOwnerUninstallBlock(
                        context = applicationContext,
                        blocked = settings.isStrictAntiTamperEnforced(),
                    )
                }
            }
        }
    }

    private fun isDeviceAdminActiveCached(): Boolean {
        return BlockerRuntimeBridge.cachedDeviceAdminActive
            ?: WatchdogNotifier.isDeviceAdminActive(applicationContext).also {
                BlockerRuntimeBridge.cachedDeviceAdminActive = it
            }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val eventType = event?.eventType ?: return
        val isStateChange = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isStateChange && eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return

        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val appLimits = appLimitsRef.get()
        val settings = settingsRef.get()
        val isProtectionActive = settings.isEffectiveStrictLockActive()
        val isSettingsPkg = ScreenGuardEvaluator.isSettingsOrInstallerPackage(pkg)

        if (isStateChange) {
            if (isSettingsPkg) {
                lastSettingsClassName = event.className?.toString()
            } else {
                lastSettingsClassName = null
                lastSettingsMentionedSentinel = false
            }

            // Rewire Mode exit tracking: when foreground leaves an active Rewire app, record exit for cooldown.
            val prevRewirePkg = activeRewirePackage
            if (prevRewirePkg != null && prevRewirePkg != pkg && !ScreenGuardEvaluator.isTransientSystemPackage(pkg)) {
                activeRewirePackage = null
                serviceScope.launch {
                    BlockerRuntimeBridge.rewireRepository?.recordAppExit(prevRewirePkg)
                }
            }
        }

        // Rewire Mode runs on its own, whether Strict Lock is on or off.
        val rewireSchedules = BlockerRuntimeBridge.latestRewireSchedules.get()
        if (!isSettingsPkg && rewireSchedules.isNotEmpty() && rewireSchedules.any { it.packageName == pkg }) {
            val nowMs = System.currentTimeMillis()
            val localTime = LocalTime.now()
            val minuteOfDay = localTime.hour * 60 + localTime.minute
            val rewireDecision = PolicyEvaluator.evaluateApp(pkg, rewireSchedules, nowMs, minuteOfDay)
            if (rewireDecision != null) {
                when (rewireDecision.state) {
                    RewireState.ALLOWED -> {
                        activeRewirePackage = pkg
                        return
                    }
                    RewireState.FRICTION_GATE,
                    RewireState.WEB_ONLY_WINDOW,
                    RewireState.COOLDOWN -> {
                        val nowElapsed = SystemClock.elapsedRealtime()
                        val lastGate = lastRewireGateTimestampMs.get()
                        if (lastGate == 0L || nowElapsed - lastGate >= BLOCK_DEBOUNCE_MS) {
                            if (lastRewireGateTimestampMs.compareAndSet(lastGate, nowElapsed)) {
                                val displayName = rewireSchedules
                                    .firstOrNull { it.targetId == rewireDecision.targetId }
                                    ?.displayName ?: pkg
                                BlockerRuntimeBridge.rewireGateLauncher?.invoke(
                                    this,
                                    pkg,
                                    displayName,
                                    rewireDecision,
                                )
                            }
                        }
                        return
                    }
                    RewireState.HARD_BLOCK -> {
                        val displayName = rewireSchedules
                            .firstOrNull { it.targetId == rewireDecision.targetId }
                            ?.displayName ?: pkg
                        executeBlock(
                            pkg,
                            GuardDecision.Block(
                                source = BlockSource.APP_TIMER,
                                matchedTarget = displayName,
                                reason = rewireDecision.reason,
                                action = GuardAction.BLOCK_AND_RETURN_HOME,
                                requireHomeAction = true,
                            ),
                        )
                        return
                    }
                }
            }
        }

        // When Sentinel Shield (Strict Lock / active Schedule) is OFF, pause all app/browser
        // blocking so the user can use blocked apps and sites freely. Only Settings/PackageInstaller
        // remains inspected if Device Admin guard is active.
        if (!isProtectionActive && !isSettingsPkg) {
            if (isStateChange) stopUsageWatch()
            return
        }

        val customBrowsers = settings.customBrowserPackages
        val isTracked = isProtectionActive && appLimits.containsKey(pkg)
        val isInspected = if (isProtectionActive) {
            ScreenGuardEvaluator.isInspectedPackage(pkg, customBrowsers)
        } else {
            isSettingsPkg
        }
        val isCustomBrowser = isProtectionActive && pkg in customBrowsers

        // Cheap early-out: content-change floods from unrelated apps must cost nothing.
        if (!isStateChange && !isTracked && !isInspected) return

        if (isStateChange) {
            if (isTracked) startUsageWatch(pkg) else if (!isInspected) stopUsageWatchIfForegroundChanged(pkg)
        }

        // Throttle tree scans triggered by content-change storms (page loads, scrolling).
        // Settings/PackageInstaller TYPE_WINDOW_STATE_CHANGED is never throttled; rapid content
        // storms in Settings use a tight 100ms throttle to avoid main-thread jank.
        if (!isStateChange && isInspected) {
            val now = SystemClock.uptimeMillis()
            if (isSettingsPkg) {
                val last = lastSettingsContentScanMs.get()
                if (now - last < SETTINGS_CONTENT_SCAN_MIN_INTERVAL_MS ||
                    !lastSettingsContentScanMs.compareAndSet(last, now)
                ) return
            } else {
                val last = lastContentScanMs.get()
                if (now - last < CONTENT_SCAN_MIN_INTERVAL_MS ||
                    !lastContentScanMs.compareAndSet(last, now)
                ) return
            }
        }

        val visibleTexts = if (isInspected) collectInspectedTexts(event, pkg, isCustomBrowser) else emptyList()

        val isDeviceAdminGuardEnforced = isSettingsPkg &&
            settings.hasCredentialsConfigured &&
            !settings.isInTemporaryUnlockWindow() &&
            isDeviceAdminActiveCached()

        val effectiveEventClass = if (isSettingsPkg && !isStateChange) {
            lastSettingsClassName ?: event.className?.toString()
        } else {
            event.className?.toString()
        }

        val isDialogWindow = event.className?.toString()
            ?.contains("Dialog", ignoreCase = true) == true
        val sentinelContextInSettings = if (isSettingsPkg) {
            val mentionsNow = ScreenGuardEvaluator.mentionsOurApp(visibleTexts)
            if (mentionsNow) {
                lastSettingsMentionedSentinel = true
            } else if (isStateChange && !isDialogWindow) {
                lastSettingsMentionedSentinel = false
            }
            lastSettingsMentionedSentinel
        } else {
            false
        }

        val decision = ScreenGuardEvaluator.evaluate(
            packageName = pkg,
            visibleTexts = visibleTexts,
            blockedDomains = emptySet(),
            blockedKeywords = if (isStateChange || isInspected) blockedKeywordsRef.get() else emptySet(),
            appLimitsByPackage = appLimits,
            isStrictAntiTamperEnforced = settings.isStrictAntiTamperEnforced(),
            eventClassName = effectiveEventClass,
            isDeviceAdminGuardEnforced = isDeviceAdminGuardEnforced,
            customBrowserPackages = customBrowsers,
            detectedInstalledBrowsers = detectedBrowsersRef.get(),
            blockUnsupportedBrowsers = settings.blockUnsupportedBrowsers,
            isProtectionActive = isProtectionActive,
            isSentinelContextInSettings = sentinelContextInSettings,
            compiledDomains = compiledDomainsRef.get(),
        )
        if (decision is GuardDecision.Block) executeBlock(pkg, decision)
    }

    private fun executeBlock(blockedPkg: String, decision: GuardDecision.Block) {
        val now = SystemClock.elapsedRealtime()

        // Smooth single-Back + Toast interception for Settings deactivation / uninstall dialogs.
        // Uses its own debounce so repeated Back actions never stack or bounce the user unexpectedly.
        if (decision.action == GuardAction.BACK_AND_NOTIFY) {
            val lastBack = lastBackNotifyTimestampMs.get()
            if (lastBack != 0L && now - lastBack < BACK_NOTIFY_DEBOUNCE_MS) return
            if (!lastBackNotifyTimestampMs.compareAndSet(lastBack, now)) return

            reassertJob?.cancel()
            val backed = performGlobalAction(GLOBAL_ACTION_BACK)
            if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
                Log.d("SentinelSecurity", "[BACK_AND_NOTIFY] pkg=$blockedPkg backed=$backed")
            }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(applicationContext, decision.reason, Toast.LENGTH_LONG).show()
            }
            recordBlockLogDebounced(now, decision)
            return
        }

        val last = lastBlockTimestampMs.get()
        val samePackage = lastBlockedPackage == blockedPkg
        if (samePackage && last != 0L && now - last < BLOCK_DEBOUNCE_MS) return
        if (!lastBlockTimestampMs.compareAndSet(last, now)) return
        lastBlockedPackage = blockedPkg

        // The block screen is the destination for blocked apps and websites: it stays visible
        // until the user taps Back to Browser / Return Home / Open Sentinel.
        // Browser blocks redirect to 1 safe tab first so reopening the browser later never loops.
        val launchOverlay: (String?) -> Unit = { browserPkg ->
            BlockerRuntimeBridge.overlayLauncher?.invoke(
                this,
                decision.matchedTarget,
                decision.reason,
                browserPkg,
            )
        }
        val isBrowserRedirect = decision.source == BlockSource.ACCESSIBILITY_BROWSER &&
            decision.matchedTarget != ScreenGuardEvaluator.UNSUPPORTED_BROWSER_TARGET &&
            (ScreenGuardEvaluator.isBrowserLike(blockedPkg) || blockedPkg in settingsRef.get().customBrowserPackages)
        val isInAppTabBlock = decision.source == BlockSource.ACCESSIBILITY_BROWSER &&
            !isBrowserRedirect &&
            ScreenGuardEvaluator.isInAppBrowserHost(blockedPkg)

        reassertJob?.cancel()
        when {
            decision.requireHomeAction -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(HOME_SETTLE_DELAY_MS)
                    launchOverlayWithReassert(null, blockedPkg, launchOverlay)
                }
            }
            isBrowserRedirect -> {
                redirectBrowserToSafeTab(blockedPkg)
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(BROWSER_REDIRECT_SETTLE_DELAY_MS)
                    launchOverlayWithReassert(blockedPkg, blockedPkg, launchOverlay)
                }
            }
            isInAppTabBlock -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(BROWSER_REDIRECT_SETTLE_DELAY_MS)
                    launchOverlayWithReassert(null, blockedPkg, launchOverlay)
                }
            }
            else -> {
                launchOverlay(null)
                // Guard against splash-to-main transitions (e.g. Reddit) or OEM background-popup
                // restrictions pushing the overlay behind: if the blocked package is still top
                // window, re-assert once, then fall back to GLOBAL_ACTION_HOME if still blocked.
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(OVERLAY_REASSERT_DELAY_MS)
                    if (currentActivePackage() == blockedPkg) {
                        launchOverlay(null)
                        delay(OVERLAY_REASSERT_DELAY_MS)
                        if (currentActivePackage() == blockedPkg) {
                            performGlobalAction(GLOBAL_ACTION_HOME)
                        }
                    }
                }
            }
        }

        recordBlockLogDebounced(now, decision)
    }

    /**
     * Launches the block overlay and retries briefly on cold start if the browser redirect
     * trampoline or system transition keeps Sentinel from reaching the foreground on attempt 1.
     */
    private suspend fun launchOverlayWithReassert(
        browserPkg: String?,
        blockedPkg: String,
        launchOverlay: (String?) -> Unit,
    ) {
        launchOverlay(browserPkg)
        repeat(COLD_START_OVERLAY_MAX_RETRIES) {
            delay(OVERLAY_REASSERT_DELAY_MS)
            val activePkg = currentActivePackage()
            if (activePkg == packageName) return
            // Re-launch if we're still stuck in the blocked app, launcher, or system transition.
            val isLauncher = activePkg != null && (
                activePkg.contains("launcher", ignoreCase = true) ||
                    activePkg.contains("home", ignoreCase = true)
                )
            if (activePkg == null ||
                activePkg == blockedPkg ||
                isLauncher ||
                ScreenGuardEvaluator.isTransientSystemPackage(activePkg)
            ) {
                launchOverlay(browserPkg)
            } else {
                // User already moved to another unrelated app; stop re-asserting.
                return
            }
        }
    }

    private fun recordBlockLogDebounced(now: Long, decision: GuardDecision.Block) {
        val lastLog = lastBlockLogTimestampMs.get()
        if (lastLog == 0L || now - lastLog >= BLOCK_LOG_DEBOUNCE_MS) {
            if (lastBlockLogTimestampMs.compareAndSet(lastLog, now)) {
                serviceScope.launch(Dispatchers.IO) {
                    BlockerRuntimeBridge.blocklistRepository?.recordBlockEvent(
                        target = decision.matchedTarget,
                        source = decision.source,
                    )
                }
            }
        }
    }

    /**
     * Zero-polling remaining-budget watch: queries [DailyUsageTracker] once on foreground entry,
     * sleeps for the exact remaining allowance, and verifies once upon wakeup before blocking.
     * Cancelled immediately on foreground exit or ACTION_SCREEN_OFF.
     */
    private fun startUsageWatch(pkg: String) {
        if (watchedPackage == pkg && usageWatchJob?.isActive == true) return
        usageWatchJob?.cancel()
        watchedPackage = pkg
        usageWatchJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                if (!settingsRef.get().isEffectiveStrictLockActive()) break
                val limit = appLimitsRef.get()[pkg] ?: break
                val todayDate = LocalDate.now().toString()
                val usageMsMap = DailyUsageTracker.queryTodayUsageMs(
                    context = applicationContext,
                    targetPackage = pkg,
                )
                val usedMs = usageMsMap[pkg] ?: 0L
                val persistedUsedToday = if (limit.lastResetDate == todayDate) limit.usedMinutesToday else 0
                val usedMinutes = maxOf(persistedUsedToday, (usedMs / 60_000L).toInt())
                BlockerRuntimeBridge.blocklistRepository?.syncDailyAppUsage(mapOf(pkg to usedMinutes), todayDate)

                val limitMs = limit.dailyLimitMinutes * 60_000L
                val effectiveUsedMs = maxOf(usedMs, persistedUsedToday * 60_000L)
                val remainingMs = (limitMs - effectiveUsedMs).coerceAtLeast(0L)

                if (limit.dailyLimitMinutes == 0 || (limit.isBlocked && limit.lastResetDate == todayDate) || remainingMs == 0L) {
                    if (!settingsRef.get().isEffectiveStrictLockActive()) break
                    val refreshed = limit.copy(
                        usedMinutesToday = maxOf(usedMinutes, limit.dailyLimitMinutes),
                        lastResetDate = todayDate,
                        isBlocked = true,
                    )
                    val decision = ScreenGuardEvaluator.evaluate(
                        packageName = pkg,
                        visibleTexts = emptyList(),
                        blockedDomains = emptySet(),
                        blockedKeywords = emptySet(),
                        appLimitsByPackage = mapOf(pkg to refreshed),
                        isProtectionActive = settingsRef.get().isEffectiveStrictLockActive(),
                    )
                    if (decision is GuardDecision.Block) {
                        withContext(Dispatchers.Main) { executeBlock(pkg, decision) }
                    }
                    break
                }

                // Sleep with zero CPU wakeups until the exact remaining allowance expires.
                delay(remainingMs.coerceAtLeast(MIN_USAGE_RECHECK_DELAY_MS))

                // Confirm the tracked app is still visible (including in split-screen) before re-verifying.
                val stillVisible = withContext(Dispatchers.Main) {
                    isPackageVisibleInApplicationWindows(pkg)
                }
                if (!stillVisible) break
            }
            if (watchedPackage == pkg) watchedPackage = null
        }
    }

    private fun currentActivePackage(): String? {
        val activeRoot = rootInActiveWindow ?: return null
        return try {
            activeRoot.packageName?.toString()
        } finally {
            recycleQuietly(activeRoot)
        }
    }

    private fun isPackageVisibleInApplicationWindows(targetPkg: String): Boolean {
        val interactiveWindows = runCatching { windows }.getOrNull()
        if (!interactiveWindows.isNullOrEmpty()) {
            for (win in interactiveWindows) {
                if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val winRoot = runCatching { win.root }.getOrNull() ?: continue
                val matches = try {
                    winRoot.packageName?.toString() == targetPkg
                } finally {
                    recycleQuietly(winRoot)
                }
                if (matches) return true
            }
            return false
        }
        return currentActivePackage() == targetPkg
    }

    private fun stopUsageWatchIfForegroundChanged(newPkg: String) {
        // Input-method / system UI windows or split-screen sibling panes must not cancel the watch
        // while the timed app is still visibly open on screen.
        val currentWatched = watchedPackage ?: return
        if (currentWatched != newPkg &&
            !ScreenGuardEvaluator.isTransientSystemPackage(newPkg) &&
            !isPackageVisibleInApplicationWindows(currentWatched)
        ) {
            stopUsageWatch()
        }
    }

    private fun stopUsageWatch() {
        usageWatchJob?.cancel()
        usageWatchJob = null
        watchedPackage = null
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (settingsRef.get().isStrictAntiTamperEnforced()) {
            WatchdogNotifier.notifyProtectionDisabled(
                context = applicationContext,
                missingAccessibility = true,
                missingDeviceAdmin = false,
            )
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (receiverRegistered) runCatching { unregisterReceiver(screenOffReceiver) }
        if (packageReceiverRegistered) runCatching { unregisterReceiver(packageChangeReceiver) }
        BlockerRuntimeBridge.isDeviceAdminLocked = {
            BlockerRuntimeBridge.latestSettings.get()?.isStrictAntiTamperEnforced() == true
        }
        reassertJob?.cancel()
        stopUsageWatch()
        BlockerRuntimeBridge.setAccessibilityRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun redirectBrowserToSafeTab(browserPkg: String) {
        val safeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(SAFE_BROWSER_REDIRECT_URL)).apply {
            setPackage(browserPkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(safeIntent) }
    }

    /**
     * Collects text from the window that produced the event.
     * Browsers and in-app browser hosts are queried strictly by their 1–3 scoped URL-bar view IDs
     * (never falling back to a full-page DFS scan, which causes jank and false positives).
     * User-added custom browsers get a tiny 25-node unfocused-URL fallback if standard IDs aren't found.
     * Bounded traversal is used only for Play Store and Settings/PackageInstaller anti-tamper.
     */
    private fun collectInspectedTexts(
        event: AccessibilityEvent,
        pkg: String,
        isCustomBrowser: Boolean = false,
    ): List<String> {
        val isBrowser = pkg in ScreenGuardEvaluator.BROWSER_PACKAGES || ScreenGuardEvaluator.isBrowserLike(pkg)
        val isInAppHost = ScreenGuardEvaluator.isInAppBrowserHost(pkg)
        // Resolve the true window root (not a child WebView node) so URL-bar view IDs in the
        // browser toolbar are always found on TYPE_WINDOW_CONTENT_CHANGED, while still targeting
        // the event's own window in split-screen / PiP.
        val source = event.source
        val root = if (isBrowser || isInAppHost || isCustomBrowser) {
            val eventWindowRoot = runCatching { source?.window?.root }.getOrNull()
            if (source != null && eventWindowRoot !== source) recycleQuietly(source)
            eventWindowRoot ?: rootInActiveWindow
        } else {
            val active = rootInActiveWindow
            if (active != null) {
                if (source != null && active !== source) recycleQuietly(source)
                active
            } else {
                source
            }
        }

        val out = ArrayList<String>(48)
        if (!(isBrowser || isInAppHost || isCustomBrowser)) {
            event.text.forEach { cs ->
                cs?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            }
            event.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)

            // Also inspect interactive windows (floating Android 15 Uninstall / Device Admin dialogs)
            // belonging to Settings or PackageInstaller so dialog overlays are never missed.
            val interactiveWindows = runCatching { windows }.getOrNull().orEmpty()
            for (win in interactiveWindows) {
                val winRoot = runCatching { win.root }.getOrNull() ?: continue
                try {
                    val winPkg = winRoot.packageName?.toString()
                    if (winPkg != null && ScreenGuardEvaluator.isSettingsOrInstallerPackage(winPkg)) {
                        collectNodeTexts(winRoot, out, budget = intArrayOf(MAX_NODES_VISITED), maxTexts = MAX_TEXTS)
                    }
                } finally {
                    recycleQuietly(winRoot)
                }
                if (out.size >= MAX_TEXTS) break
            }
        }

        if (root == null) return out
        try {
            if (isBrowser || isInAppHost || isCustomBrowser) {
                val urlTexts = ArrayList<String>(2)
                for (id in ScreenGuardEvaluator.urlBarViewIds(pkg)) {
                    val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull().orEmpty()
                    for (node in nodes) {
                        // Never block while the user is actively typing/autocompleting in the address bar.
                        // Only inspect the URL bar once it loses focus (after pressing Enter / navigating).
                        if (!node.isFocused) {
                            node.text?.toString()?.takeIf { it.isNotBlank() }?.let(urlTexts::add)
                        }
                        recycleQuietly(node)
                    }
                    if (urlTexts.isNotEmpty()) return urlTexts
                }
                if (isCustomBrowser) {
                    collectCustomBrowserUrlCandidates(root, urlTexts, budget = intArrayOf(MAX_CUSTOM_BROWSER_NODES))
                    return urlTexts
                }
                return emptyList()
            }
            collectNodeTexts(root, out, budget = intArrayOf(MAX_NODES_VISITED), maxTexts = MAX_TEXTS)
            return out
        } finally {
            recycleQuietly(root)
        }
    }

    private fun collectCustomBrowserUrlCandidates(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        budget: IntArray,
    ) {
        if (budget[0]-- <= 0 || out.size >= 4) return
        if (!node.isFocused) {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty() && text.contains('.') && !text.contains(' ')) {
                out.add(text)
            }
        }
        for (i in 0 until node.childCount) {
            if (budget[0] <= 0 || out.size >= 4) break
            val child = node.getChild(i) ?: continue
            collectCustomBrowserUrlCandidates(child, out, budget)
            recycleQuietly(child)
        }
    }

    private fun collectNodeTexts(
        node: AccessibilityNodeInfo,
        out: MutableList<String>,
        budget: IntArray,
        maxTexts: Int,
    ) {
        if (budget[0]-- <= 0 || out.size >= maxTexts) return
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)

        for (i in 0 until node.childCount) {
            if (budget[0] <= 0 || out.size >= maxTexts) break
            val child = node.getChild(i) ?: continue
            collectNodeTexts(child, out, budget, maxTexts)
            recycleQuietly(child)
        }
    }

    @Suppress("DEPRECATION")
    private fun recycleQuietly(node: AccessibilityNodeInfo) {
        // No-op on API 33+, required on API 26-32 to avoid pool exhaustion.
        runCatching { node.recycle() }
    }

    companion object {
        const val SAFE_BROWSER_REDIRECT_URL = "https://www.google.com"
        private const val BLOCK_DEBOUNCE_MS = 350L
        private const val BACK_NOTIFY_DEBOUNCE_MS = 700L
        private const val BLOCK_LOG_DEBOUNCE_MS = 2_000L
        private const val HOME_SETTLE_DELAY_MS = 380L
        private const val BROWSER_REDIRECT_SETTLE_DELAY_MS = 320L
        private const val OVERLAY_REASSERT_DELAY_MS = 350L
        private const val COLD_START_OVERLAY_MAX_RETRIES = 3
        private const val CONTENT_SCAN_MIN_INTERVAL_MS = 400L
        private const val SETTINGS_CONTENT_SCAN_MIN_INTERVAL_MS = 100L
        private const val MIN_USAGE_RECHECK_DELAY_MS = 1_000L
        private const val MAX_CUSTOM_BROWSER_NODES = 25
        private const val MAX_NODES_VISITED = 220
        private const val MAX_TEXTS = 80
    }
}
