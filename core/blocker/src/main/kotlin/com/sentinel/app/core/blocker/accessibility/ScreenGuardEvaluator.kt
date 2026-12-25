package com.sentinel.app.core.blocker.accessibility

import com.sentinel.app.core.blocker.domain.CompiledDomainRules
import com.sentinel.app.core.blocker.domain.DomainMatcher
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockSource
import java.util.Locale

enum class GuardAction {
    ALLOW,
    BACK_AND_NOTIFY,
    BLOCK_AND_RETURN_HOME,
}

sealed interface GuardDecision {
    data object Allow : GuardDecision
    data class Block(
        val source: BlockSource,
        val matchedTarget: String,
        val reason: String,
        val action: GuardAction = GuardAction.BLOCK_AND_RETURN_HOME,
        val requireHomeAction: Boolean = false,
    ) : GuardDecision
}

/**
 * Pure, unit-testable accessibility guard evaluator for FocusShield Phase 2:
 * 1. Installed App Timer Enforcement (0m instant block or daily allowance exhausted)
 * 2. Play Store Uninstalled App Blocking
 * 3. Cross-Browser URL Address Bar Fallback
 * 4. Unstoppable Anti-Tamper Guard (Settings & Package Installer, bypassed only during 5-min temp unlock)
 */
object ScreenGuardEvaluator {

    const val PLAY_STORE_PACKAGE = "com.android.vending"
    const val SETTINGS_PACKAGE = "com.android.settings"
    const val UNSUPPORTED_BROWSER_TARGET = "Unsupported Browser"

    val PACKAGE_INSTALLER_PACKAGES: Set<String> = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        // Android 10+ uninstall confirmation + permission screens live here.
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.oplus.packageinstaller",
    )

    /** Windows that appear on top of an app without that app having left the foreground. */
    private val TRANSIENT_SYSTEM_PACKAGES: Set<String> = setOf(
        "com.android.systemui",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.touchtype.swiftkey",
        "android",
    )

    /**
     * Common messaging / mail / feed apps that open web links inside in-app WebViews or
     * embedded Custom Tabs. Only URL-bar view IDs (never chat text) are inspected here.
     */
    val IN_APP_BROWSER_HOST_PACKAGES: Set<String> = setOf(
        "com.google.android.gm",
        "com.discord",
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.Slack",
        "com.microsoft.office.outlook",
        "com.linkedin.android",
        "com.facebook.orca",
        "org.thoughtcrime.securesms",
    )

    fun isInAppBrowserHost(pkg: String): Boolean = pkg in IN_APP_BROWSER_HOST_PACKAGES

    fun isTransientSystemPackage(pkg: String): Boolean =
        pkg in TRANSIENT_SYSTEM_PACKAGES || pkg.contains("inputmethod") || pkg.contains("keyboard")

    val OEM_SETTINGS_PACKAGES: Set<String> = setOf(
        "com.miui.securitycenter",
        "com.oplus.safecenter",
        "com.coloros.safecenter",
        "com.iqoo.secure",
        "com.huawei.systemmanager",
        "com.samsung.android.lool",
    )

    fun isSettingsOrInstallerPackage(pkg: String): Boolean =
        pkg == SETTINGS_PACKAGE ||
            pkg in PACKAGE_INSTALLER_PACKAGES ||
            pkg in OEM_SETTINGS_PACKAGES

    fun isInspectedPackage(pkg: String, customBrowserPackages: Set<String> = emptySet()): Boolean =
        isSettingsOrInstallerPackage(pkg) ||
            pkg in BROWSER_PACKAGES ||
            isBrowserLike(pkg) ||
            isInAppBrowserHost(pkg) ||
            pkg in customBrowserPackages

    /** Core system/browser packages that must never be blocked as keyword-matched apps themselves. */
    private fun isProtectedSystemOrBrowser(
        pkg: String,
        customBrowserPackages: Set<String> = emptySet(),
    ): Boolean =
        pkg == PLAY_STORE_PACKAGE ||
            isSettingsOrInstallerPackage(pkg) ||
            pkg in BROWSER_PACKAGES ||
            isBrowserLike(pkg) ||
            pkg in customBrowserPackages

    /** Catches beta/canary/fork builds of the major browser families. */
    fun isBrowserLike(pkg: String): Boolean =
        pkg in BROWSER_PACKAGES ||
            pkg.startsWith("com.chrome.") ||
            pkg.startsWith("org.mozilla.") ||
            pkg.startsWith("com.brave.browser") ||
            pkg.startsWith("com.sec.android.app.sbrowser") ||
            pkg.startsWith("com.opera.")

    /**
     * Strictly scoped URL-bar / Chrome Custom Tab resource IDs for the given package (1–3 IDs).
     * Avoids running 15 cross-browser Accessibility IPC lookups on every browser event.
     */
    fun urlBarViewIds(pkg: String): List<String> = when {
        pkg == "com.android.chrome" ||
            pkg.startsWith("com.chrome.") ||
            pkg == "com.google.android.apps.chrome" ||
            pkg.startsWith("com.brave.browser") -> listOf(
            "$pkg:id/url_bar",
            "$pkg:id/origin",
        )
        pkg.startsWith("org.mozilla.") -> listOf(
            "$pkg:id/mozac_browser_toolbar_url_view",
            "$pkg:id/url_bar_title",
        )
        pkg == "com.microsoft.emmx" -> listOf(
            "$pkg:id/url_bar",
            "$pkg:id/location_bar_edit_text",
        )
        pkg.startsWith("com.sec.android.app.sbrowser") -> listOf(
            "$pkg:id/location_bar_edit_text",
            "$pkg:id/url_bar",
        )
        pkg.startsWith("com.opera.") -> listOf(
            "$pkg:id/url_field",
            "$pkg:id/url_bar",
        )
        pkg == "com.duckduckgo.mobile.android" -> listOf(
            "$pkg:id/omnibarTextInput",
        )
        isInAppBrowserHost(pkg) -> listOf(
            "com.android.chrome:id/origin",
            "com.android.chrome:id/url_bar",
            "$pkg:id/web_url",
        )
        else -> listOf(
            "$pkg:id/url_bar",
            "$pkg:id/location_bar_edit_text",
            "$pkg:id/url_field",
            "$pkg:id/omnibox_text_input",
            "$pkg:id/address_bar",
            "$pkg:id/url",
        )
    }

    val BROWSER_PACKAGES: Set<String> = setOf(
        "com.android.chrome",
        "org.mozilla.firefox",
        "com.brave.browser",
        "com.microsoft.emmx",
        "com.opera.browser",
        "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android",
        "com.opera.mini.native",
        "com.kiwibrowser.browser",
        "com.vivaldi.browser",
        "com.yandex.browser",
        "org.mozilla.fenix",
        "org.mozilla.focus",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.google.android.apps.chrome",
        "com.android.browser",
        "com.mi.globalbrowser",
    )

    private val KEYWORD_SANITIZER = Regex("[^a-z0-9.]")

    private val SETTINGS_TAMPER_APP_MARKERS = setOf(
        "sentinel",
        "sentinel guard",
        "sentinel uninstall guard",
        "focusshield",
        "focus shield",
        "focusshield guard",
        "focusshield uninstall guard",
        "serious blocker",
        "androidblockerserious",
    )

    /** Destructive Settings sub-screens / confirmation dialogs guarded under Strict Lock. */
    private val SENSITIVE_SETTINGS_CLASS_MARKERS = setOf(
        "vpnsettings",
        "appstorage",
        "storagedashboard",
        "usageaccessdetails",
        "usageaccesssettings",
        "appstateusagebridge",
        "uninstallactivity",
        "uninstalleractivity",
        "uninstallalertdialog",
        "uninstallappprogress",
    )

    private val DESTRUCTIVE_SETTINGS_DIALOG_MARKERS = setOf(
        "if you force stop",
        "force stop?",
        "delete app data?",
        "clear app data",
        "all of this app's data will be deleted",
        "clear storage?",
        "disconnect vpn",
        "forget vpn",
        "permit usage access",
    )

    private val ACCESSIBILITY_TOGGLE_CLASS_MARKERS = setOf(
        "toggleaccessibilityservicepreferencefragment",
    )

    private val ACCESSIBILITY_TOGGLE_ACTION_MARKERS = setOf(
        "use sentinel",
        "use sentinel guard",
        "use focusshield guard",
        "stop sentinel",
    )

    private val DEVICE_ADMIN_CLASS_MARKERS = setOf(
        "deviceadminadd",
        "deviceadminsettings",
    )

    private val DEVICE_ADMIN_ACTION_MARKERS = setOf(
        "deactivate",
        "deactivate & uninstall",
        "deactivate and uninstall",
        "deactivate this device admin app",
        "manage device admin",
        "device admin apps",
    )

    fun mentionsOurApp(visibleTexts: List<String>): Boolean =
        visibleTexts.any { raw ->
            val lowered = raw.trim().lowercase(Locale.ROOT)
            lowered.isNotEmpty() && SETTINGS_TAMPER_APP_MARKERS.any { marker -> lowered.contains(marker) }
        }

    fun evaluate(
        packageName: String,
        visibleTexts: List<String>,
        blockedDomains: Set<String>,
        blockedKeywords: Set<String>,
        appLimitsByPackage: Map<String, AppLimit> = emptyMap(),
        isStrictAntiTamperEnforced: Boolean = false,
        eventClassName: String? = null,
        isDeviceAdminGuardEnforced: Boolean = false,
        customBrowserPackages: Set<String> = emptySet(),
        detectedInstalledBrowsers: Set<String> = emptySet(),
        blockUnsupportedBrowsers: Boolean = false,
        isProtectionActive: Boolean = true,
        isSentinelContextInSettings: Boolean = false,
        compiledDomains: CompiledDomainRules? = null,
    ): GuardDecision {
        // Play Store is never scanned or blocked; blocked apps are caught on launch in O(1).
        if (packageName == PLAY_STORE_PACKAGE) return GuardDecision.Allow

        if (isProtectionActive) {
            // 1. Installed App Daily Timer Check (O(1) fast path, no node scan needed)
            val appLimit = appLimitsByPackage[packageName]
            if (appLimit != null && (appLimit.dailyLimitMinutes == 0 || appLimit.isBlocked || appLimit.remainingMinutes <= 0)) {
                val reason = if (appLimit.dailyLimitMinutes == 0) {
                    "${appLimit.appName} is blocked by Sentinel."
                } else {
                    "You reached your ${appLimit.dailyLimitMinutes}m daily limit for ${appLimit.appName}."
                }
                return GuardDecision.Block(
                    source = BlockSource.APP_TIMER,
                    matchedTarget = appLimit.appName,
                    reason = reason,
                    requireHomeAction = false,
                )
            }

            // 1b. Direct Foreground App Match against Blocked Apps (exact package or dot-delimited segment)
            val loweredPkg = packageName.lowercase(Locale.ROOT)
            if (!isProtectedSystemOrBrowser(packageName, customBrowserPackages) && !isTransientSystemPackage(loweredPkg)) {
                val pkgSegments = loweredPkg.split('.')
                for (keyword in blockedKeywords) {
                    val clean = keyword.trim().lowercase(Locale.ROOT).replace(KEYWORD_SANITIZER, "")
                    if (clean.length < 3) continue
                    val matched = if (clean.contains('.')) {
                        loweredPkg == clean
                    } else {
                        loweredPkg == clean || pkgSegments.any { it == clean }
                    }
                    if (matched) {
                        return GuardDecision.Block(
                            source = BlockSource.ACCESSIBILITY_PLAY_STORE,
                            matchedTarget = keyword.replaceFirstChar { it.uppercase() },
                            reason = "\"$keyword\" is on your Sentinel block list.",
                            requireHomeAction = false,
                        )
                    }
                }
            }

            // 1c. Unsupported Browser Anti-Bypass Guard (when enabled, blocks browsers outside the monitored set)
            if (blockUnsupportedBrowsers &&
                packageName in detectedInstalledBrowsers &&
                !isBrowserLike(packageName) &&
                packageName !in customBrowserPackages
            ) {
                return GuardDecision.Block(
                    source = BlockSource.ACCESSIBILITY_BROWSER,
                    matchedTarget = UNSUPPORTED_BROWSER_TARGET,
                    reason = "This browser is not in your Protected Browsers list. Add it in Sentinel Blocks or use a supported browser.",
                    requireHomeAction = false,
                )
            }
        }

        if (visibleTexts.isEmpty()) return GuardDecision.Allow
        val loweredTexts = visibleTexts.map { it.trim().lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }
        if (loweredTexts.isEmpty()) return GuardDecision.Allow

        return when {
            isSettingsOrInstallerPackage(packageName) -> evaluateAntiTamper(
                packageName = packageName,
                loweredTexts = loweredTexts,
                isStrictAntiTamperEnforced = isStrictAntiTamperEnforced,
                eventClassName = eventClassName,
                isDeviceAdminGuardEnforced = isDeviceAdminGuardEnforced,
                isSentinelContextInSettings = isSentinelContextInSettings,
            )
            isProtectionActive &&
                (isBrowserLike(packageName) || isInAppBrowserHost(packageName) || packageName in customBrowserPackages) -> {
                evaluateBrowser(loweredTexts, blockedDomains, compiledDomains)
            }
            else -> GuardDecision.Allow
        }
    }

    private fun evaluateAntiTamper(
        packageName: String,
        loweredTexts: List<String>,
        isStrictAntiTamperEnforced: Boolean,
        eventClassName: String? = null,
        isDeviceAdminGuardEnforced: Boolean = false,
        isSentinelContextInSettings: Boolean = false,
    ): GuardDecision {
        if (!isStrictAntiTamperEnforced && !isDeviceAdminGuardEnforced) return GuardDecision.Allow

        val mentionsOurApp = loweredTexts.any { text ->
            SETTINGS_TAMPER_APP_MARKERS.any { marker -> text.contains(marker) }
        }
        val loweredClass = eventClassName?.lowercase(Locale.ROOT).orEmpty()

        // Force-stop / clear-data confirmation dialogs often omit the app name in the dialog body
        // while still originating from Sentinel's App Info / Storage screen. Only intercept these
        // generic dialogs when Sentinel is on screen or was the immediately preceding Settings screen
        // so unrelated apps' Force Stop / Clear Data dialogs are never blocked.
        val isDestructiveDialog = isStrictAntiTamperEnforced &&
            (mentionsOurApp || isSentinelContextInSettings) &&
            loweredTexts.any { text -> DESTRUCTIVE_SETTINGS_DIALOG_MARKERS.any { text.contains(it) } }

        if (!mentionsOurApp && !isDestructiveDialog) return GuardDecision.Allow

        // 1. PackageInstaller / PermissionController / OEM Security Center acting on Sentinel
        if (isStrictAntiTamperEnforced && (packageName in PACKAGE_INSTALLER_PACKAGES || packageName in OEM_SETTINGS_PACKAGES)) {
            return GuardDecision.Block(
                source = BlockSource.ACCESSIBILITY_SETTINGS_TAMPER,
                matchedTarget = "Strict Lock",
                reason = "Strict Lock is active. Unlock inside Sentinel first.",
                action = GuardAction.BACK_AND_NOTIFY,
                requireHomeAction = false,
            )
        }

        // 2. Device Admin deactivation screen (DeviceAdminAdd / "Deactivate & uninstall")
        val isDeviceAdminScreen = (loweredClass.isNotEmpty() && DEVICE_ADMIN_CLASS_MARKERS.any { loweredClass.contains(it) }) ||
            loweredTexts.any { text -> DEVICE_ADMIN_ACTION_MARKERS.any { text.contains(it) } }
        if (isDeviceAdminScreen) {
            return GuardDecision.Block(
                source = BlockSource.ACCESSIBILITY_SETTINGS_TAMPER,
                matchedTarget = "Strict Lock",
                reason = "Strict Lock is active. Unlock inside Sentinel first.",
                action = GuardAction.BACK_AND_NOTIFY,
                requireHomeAction = false,
            )
        }

        if (!isStrictAntiTamperEnforced) return GuardDecision.Allow

        // 3. Accessibility service toggle screen for Sentinel
        val isAccessibilityToggleScreen = (loweredClass.isNotEmpty() && ACCESSIBILITY_TOGGLE_CLASS_MARKERS.any { loweredClass.contains(it) }) ||
            loweredTexts.any { text -> ACCESSIBILITY_TOGGLE_ACTION_MARKERS.any { text.contains(it) } }
        if (isAccessibilityToggleScreen) {
            return GuardDecision.Block(
                source = BlockSource.ACCESSIBILITY_SETTINGS_TAMPER,
                matchedTarget = "Strict Lock",
                reason = "Strict Lock is active. Unlock inside Sentinel first.",
                action = GuardAction.BACK_AND_NOTIFY,
                requireHomeAction = false,
            )
        }

        // 4. Destructive Settings sub-screens / confirmation dialogs (Force Stop confirm, Clear
        // Storage / Data, VPN Disconnect / Forget, Usage Access revoke)
        val isSensitiveSettingsSubscreen =
            isDestructiveDialog ||
                (loweredClass.isNotEmpty() && SENSITIVE_SETTINGS_CLASS_MARKERS.any { loweredClass.contains(it) })
        if (isSensitiveSettingsSubscreen) {
            return GuardDecision.Block(
                source = BlockSource.ACCESSIBILITY_SETTINGS_TAMPER,
                matchedTarget = "Strict Lock",
                reason = "Strict Lock is active. Unlock inside Sentinel first.",
                action = GuardAction.BACK_AND_NOTIFY,
                requireHomeAction = false,
            )
        }

        // Ordinary Sentinel App Info or unrelated Settings screens are allowed so the user is not
        // aggressively bounced out; tapping Uninstall, Deactivate, Force Stop, Clear Storage, or
        // VPN/Usage-Access controls hits cases 1-4 above.
        return GuardDecision.Allow
    }

    private fun evaluateBrowser(
        loweredTexts: List<String>,
        blockedDomains: Set<String>,
        compiledDomains: CompiledDomainRules? = null,
    ): GuardDecision {
        for (text in loweredTexts) {
            if (!text.contains(".") || text.contains(" ")) continue
            val isMatch = if (compiledDomains != null) {
                DomainMatcher.isBlocked(text, compiledDomains)
            } else {
                DomainMatcher.isBlocked(text, blockedDomains)
            }
            if (isMatch) {
                val host = DomainMatcher.normalize(text)
                return GuardDecision.Block(
                    source = BlockSource.ACCESSIBILITY_BROWSER,
                    matchedTarget = host,
                    reason = "\"$host\" is blocked across all browsers by Sentinel.",
                    requireHomeAction = false,
                )
            }
        }
        return GuardDecision.Allow
    }
}
