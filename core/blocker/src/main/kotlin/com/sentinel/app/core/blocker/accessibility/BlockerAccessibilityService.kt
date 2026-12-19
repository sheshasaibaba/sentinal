package com.sentinel.app.core.blocker.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.usage.DailyUsageTracker
import com.sentinel.app.core.blocker.watchdog.WatchdogNotifier
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.repository.DefaultBlockRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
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
    private val blockedDomainsRef = AtomicReference<Set<String>>(DefaultBlockRules.domains.toSet())
    private val blockedKeywordsRef = AtomicReference<Set<String>>(DefaultBlockRules.keywords.toSet())
    private val appLimitsRef = AtomicReference<Map<String, AppLimit>>(emptyMap())
    private val settingsRef = AtomicReference<FocusShieldSettings>(FocusShieldSettings())
    private val detectedBrowsersRef = AtomicReference<Set<String>>(emptySet())

    private val lastBlockTimestampMs = AtomicLong(0L)
    private val lastBlockLogTimestampMs = AtomicLong(0L)
    private val lastContentScanMs = AtomicLong(0L)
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
        if (WatchdogNotifier.isDeviceAdminActive(applicationContext)) {
            WatchdogNotifier.cancelProtectionAlert(applicationContext)
        }

        receiverRegistered = runCatching {
            registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        }.isSuccess
        packageReceiverRegistered = runCatching {
            val pkgFilter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addDataScheme("package")
            }
            registerReceiver(packageChangeReceiver, pkgFilter)
        }.isSuccess
        refreshDetectedBrowsers()

        BlockerRuntimeBridge.blocklistRepository?.let { repo ->
            serviceScope.launch {
                repo.observeEnabledDomainPatterns().collectLatest { blockedDomainsRef.set(it) }
            }
            serviceScope.launch {
                repo.observeEnabledKeywords().collectLatest { blockedKeywordsRef.set(it) }
            }
            serviceScope.launch {
                repo.observeAppLimits().collectLatest { limits ->
                    appLimitsRef.set(limits.associateBy { it.packageName })
                }
            }
        }

        BlockerRuntimeBridge.settingsRepository?.let { repo ->
            serviceScope.launch {
                repo.settings.collectLatest { settingsRef.set(it) }
            }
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
        val customBrowsers = settings.customBrowserPackages
        val isTracked = appLimits.containsKey(pkg)
        val isInspected = ScreenGuardEvaluator.isInspectedPackage(pkg, customBrowsers)
        val isCustomBrowser = pkg in customBrowsers

        // Cheap early-out: content-change floods from unrelated apps must cost nothing.
        if (!isStateChange && !isTracked && !isInspected) return

        if (isStateChange) {
            if (isTracked) startUsageWatch(pkg) else if (!isInspected) stopUsageWatchIfForegroundChanged(pkg)
        }

        // Throttle tree scans triggered by content-change storms (page loads, scrolling).
        if (!isStateChange && isInspected) {
            val now = SystemClock.uptimeMillis()
            val last = lastContentScanMs.get()
            if (now - last < CONTENT_SCAN_MIN_INTERVAL_MS || !lastContentScanMs.compareAndSet(last, now)) return
        }

        val visibleTexts = if (isInspected) collectInspectedTexts(event, pkg, isCustomBrowser) else emptyList()

        val isSettingsPkg = pkg == ScreenGuardEvaluator.SETTINGS_PACKAGE ||
            pkg in ScreenGuardEvaluator.PACKAGE_INSTALLER_PACKAGES
        val isDeviceAdminGuardEnforced = isSettingsPkg &&
            settings.hasCredentialsConfigured &&
            !settings.isInTemporaryUnlockWindow() &&
            WatchdogNotifier.isDeviceAdminActive(applicationContext)

        val decision = ScreenGuardEvaluator.evaluate(
            packageName = pkg,
            visibleTexts = visibleTexts,
            blockedDomains = blockedDomainsRef.get(),
            blockedKeywords = if (isStateChange || isInspected) blockedKeywordsRef.get() else emptySet(),
            appLimitsByPackage = appLimits,
            isStrictAntiTamperEnforced = settings.isStrictAntiTamperEnforced(),
            eventClassName = event.className?.toString(),
            isDeviceAdminGuardEnforced = isDeviceAdminGuardEnforced,
            customBrowserPackages = customBrowsers,
            detectedInstalledBrowsers = detectedBrowsersRef.get(),
            blockUnsupportedBrowsers = settings.blockUnsupportedBrowsers,
        )
        if (decision is GuardDecision.Block) executeBlock(pkg, decision)
    }

    private fun executeBlock(blockedPkg: String, decision: GuardDecision.Block) {
        val now = SystemClock.elapsedRealtime()
        val last = lastBlockTimestampMs.get()
        if (last != 0L && now - last < BLOCK_DEBOUNCE_MS) return
        if (!lastBlockTimestampMs.compareAndSet(last, now)) return

        // The block screen is the destination: it is launched on top and stays visible until
        // the user explicitly taps Back to Browser / Return Home / Open Sentinel.
        // - Settings anti-tamper leaves Settings via HOME first.
        // - Browser blocks redirect the browser to a fresh safe tab first so reopening the
        //   browser later never traps the user on the persisted blocked tab.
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
                // Dismiss system dialogs (like PackageInstaller uninstall confirmation) with BACK first,
                // then exit to HOME so Settings/App Info does not remain open in the task stack.
                performGlobalAction(GLOBAL_ACTION_BACK)
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(80L)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    delay(HOME_SETTLE_DELAY_MS)
                    launchOverlay(null)
                }
            }
            isBrowserRedirect -> {
                redirectBrowserToSafeTab(blockedPkg)
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(BROWSER_REDIRECT_SETTLE_DELAY_MS)
                    launchOverlay(blockedPkg)
                }
            }
            isInAppTabBlock -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(BROWSER_REDIRECT_SETTLE_DELAY_MS)
                    launchOverlay(null)
                }
            }
            else -> {
                launchOverlay(null)
                // Guard against splash-to-main transitions (e.g. Reddit) pushing the overlay behind
                // within the first ~250ms: if the blocked package is still top window, re-assert once.
                reassertJob = serviceScope.launch(Dispatchers.Main) {
                    delay(OVERLAY_REASSERT_DELAY_MS)
                    val activeRoot = rootInActiveWindow
                    val activePkg = activeRoot?.packageName?.toString()
                    activeRoot?.let(::recycleQuietly)
                    if (activePkg == blockedPkg) {
                        launchOverlay(null)
                    }
                }
            }
        }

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
                val limit = appLimitsRef.get()[pkg] ?: break
                val usageMsMap = DailyUsageTracker.queryTodayUsageMs(
                    context = applicationContext,
                    targetPackage = pkg,
                )
                val usedMs = usageMsMap[pkg] ?: 0L
                val usedMinutes = maxOf(limit.usedMinutesToday, (usedMs / 60_000L).toInt())
                BlockerRuntimeBridge.blocklistRepository?.syncDailyAppUsage(mapOf(pkg to usedMinutes))

                val limitMs = limit.dailyLimitMinutes * 60_000L
                val effectiveUsedMs = maxOf(usedMs, limit.usedMinutesToday * 60_000L)
                val remainingMs = (limitMs - effectiveUsedMs).coerceAtLeast(0L)

                if (limit.dailyLimitMinutes == 0 || limit.isBlocked || remainingMs == 0L) {
                    val refreshed = limit.copy(usedMinutesToday = maxOf(usedMinutes, limit.dailyLimitMinutes))
                    val decision = ScreenGuardEvaluator.evaluate(
                        packageName = pkg,
                        visibleTexts = emptyList(),
                        blockedDomains = emptySet(),
                        blockedKeywords = emptySet(),
                        appLimitsByPackage = mapOf(pkg to refreshed),
                    )
                    if (decision is GuardDecision.Block) {
                        withContext(Dispatchers.Main) { executeBlock(pkg, decision) }
                    }
                    break
                }

                // Sleep with zero CPU wakeups until the exact remaining allowance expires.
                delay(remainingMs.coerceAtLeast(MIN_USAGE_RECHECK_DELAY_MS))

                // Confirm the tracked app is still in the foreground before re-verifying usage.
                val activePkg = withContext(Dispatchers.Main) {
                    val activeRoot = rootInActiveWindow
                    val name = activeRoot?.packageName?.toString()
                    activeRoot?.let(::recycleQuietly)
                    name
                }
                if (activePkg != null && activePkg != pkg) break
            }
            if (watchedPackage == pkg) watchedPackage = null
        }
    }

    private fun stopUsageWatchIfForegroundChanged(newPkg: String) {
        // Input-method / system UI windows must not cancel the watch of the app being typed in.
        if (watchedPackage != null && watchedPackage != newPkg && !ScreenGuardEvaluator.isTransientSystemPackage(newPkg)) {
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
        // For Settings, PackageInstaller, and Play Store, prefer rootInActiveWindow so a partial
        // child event.source (e.g. only an "OK" button or dialog title) never hides the app name
        // or uninstall text elsewhere in the dialog.
        val root = if (isBrowser || isInAppHost || isCustomBrowser) {
            event.source ?: rootInActiveWindow
        } else {
            rootInActiveWindow ?: event.source
        }

        val out = ArrayList<String>(32)
        if (!(isBrowser || isInAppHost || isCustomBrowser)) {
            event.text?.forEach { cs ->
                cs?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            }
            event.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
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
        private const val BLOCK_LOG_DEBOUNCE_MS = 2_000L
        private const val HOME_SETTLE_DELAY_MS = 380L
        private const val BROWSER_REDIRECT_SETTLE_DELAY_MS = 180L
        private const val OVERLAY_REASSERT_DELAY_MS = 280L
        private const val CONTENT_SCAN_MIN_INTERVAL_MS = 400L
        private const val MIN_USAGE_RECHECK_DELAY_MS = 1_000L
        private const val MAX_CUSTOM_BROWSER_NODES = 25
        private const val MAX_NODES_VISITED = 220
        private const val MAX_TEXTS = 80
    }
}
