package com.sentinel.app.core.blocker.accessibility

import com.sentinel.app.core.blocker.domain.DomainMatcher
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockSource

sealed interface GuardDecision {
    data object Allow : GuardDecision
    data class Block(
        val source: BlockSource,
        val matchedTarget: String,
        val reason: String,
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

    fun isInspectedPackage(pkg: String, customBrowserPackages: Set<String> = emptySet()): Boolean =
        pkg == PLAY_STORE_PACKAGE ||
            pkg == SETTINGS_PACKAGE ||
            pkg in PACKAGE_INSTALLER_PACKAGES ||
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
            pkg == SETTINGS_PACKAGE ||
            pkg in PACKAGE_INSTALLER_PACKAGES ||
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

    private val PLAY_STORE_ACTION_MARKERS = setOf(
        "install",
        "get",
        "update",
        "open",
        "uninstall",
        "what's new",
        "about this app",
    )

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

    private val SETTINGS_TAMPER_ACTION_MARKERS = setOf(
        "force stop",
        "uninstall",
        "do you want to uninstall",
        "uninstall this app",
        "disable",
        "clear storage",
        "clear data",
        "use sentinel guard",
        "use focusshield guard",
        "deactivate",
        "deactivate this device admin app",
        "disconnect vpn",
        "forget vpn",
        "always-on vpn",
        "device admin",
        "accessibility",
    )

    private val SETTINGS_TAMPER_CLASS_MARKERS = setOf(
        "installedappdetails",
        "deviceadminadd",
        "uninstallactivity",
        "uninstalleractivity",
        "uninstallalertdialog",
        "uninstallappprogress",
        "vpnsettings",
        "accessibilitysettings",
        "toggleaccessibilityservicepreferencefragment",
        "subsettings",
    )

    private val DEVICE_ADMIN_CLASS_MARKERS = setOf(
        "deviceadminadd",
        "deviceadminsettings",
    )

    private val DEVICE_ADMIN_ACTION_MARKERS = setOf(
        "deactivate",
        "deactivate this device admin app",
        "device admin",
    )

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
    ): GuardDecision {
        // 1. Installed App Daily Timer Check (O(1) fast path, no node scan needed)
        val appLimit = appLimitsByPackage[packageName]
        if (appLimit != null && (appLimit.dailyLimitMinutes == 0 || appLimit.isBlocked || appLimit.remainingMinutes <= 0)) {
            val reason = if (appLimit.dailyLimitMinutes == 0) {
                "${appLimit.appName} is instant-blocked by Sentinel."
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
        val loweredPkg = packageName.lowercase()
        if (!isProtectedSystemOrBrowser(packageName, customBrowserPackages) && !isTransientSystemPackage(loweredPkg)) {
            val pkgSegments = loweredPkg.split('.')
            for (keyword in blockedKeywords) {
                val clean = keyword.trim().lowercase().replace(KEYWORD_SANITIZER, "")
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
                reason = "This browser isn't in your Protected Browsers list. Add it in Sentinel → Blocks or use a supported browser.",
                requireHomeAction = false,
            )
        }

        if (visibleTexts.isEmpty()) return GuardDecision.Allow
        val loweredTexts = visibleTexts.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (loweredTexts.isEmpty()) return GuardDecision.Allow

        return when (packageName) {
            PLAY_STORE_PACKAGE -> evaluatePlayStore(loweredTexts, blockedKeywords)
            SETTINGS_PACKAGE, in PACKAGE_INSTALLER_PACKAGES -> evaluateAntiTamper(
                packageName = packageName,
                loweredTexts = loweredTexts,
                isStrictAntiTamperEnforced = isStrictAntiTamperEnforced,
                eventClassName = eventClassName,
                isDeviceAdminGuardEnforced = isDeviceAdminGuardEnforced,
            )
            else -> if (isBrowserLike(packageName) || isInAppBrowserHost(packageName) || packageName in customBrowserPackages) {
                evaluateBrowser(loweredTexts, blockedDomains)
            } else {
                GuardDecision.Allow
            }
        }
    }

    private fun evaluatePlayStore(
        loweredTexts: List<String>,
        blockedKeywords: Set<String>,
    ): GuardDecision {
        val hasListingContext = loweredTexts.any { text ->
            PLAY_STORE_ACTION_MARKERS.any { marker -> text.contains(marker) }
        }
        if (!hasListingContext) return GuardDecision.Allow

        for (keyword in blockedKeywords) {
            val clean = keyword.trim().lowercase()
            if (clean.length < 2) continue
            if (loweredTexts.any { it.contains(clean) }) {
                return GuardDecision.Block(
                    source = BlockSource.ACCESSIBILITY_PLAY_STORE,
                    matchedTarget = "Play Store: $keyword",
                    reason = "Installing \"$keyword\" is blocked by Sentinel.",
                    requireHomeAction = false,
                )
            }
        }
        return GuardDecision.Allow
    }

    private fun evaluateAntiTamper(
        packageName: String,
        loweredTexts: List<String>,
        isStrictAntiTamperEnforced: Boolean,
        eventClassName: String? = null,
        isDeviceAdminGuardEnforced: Boolean = false,
    ): GuardDecision {
        if (!isStrictAntiTamperEnforced && !isDeviceAdminGuardEnforced) return GuardDecision.Allow

        val mentionsOurApp = loweredTexts.any { text ->
            SETTINGS_TAMPER_APP_MARKERS.any { marker -> text.contains(marker) }
        }
        if (!mentionsOurApp) return GuardDecision.Allow

        val loweredClass = eventClassName?.lowercase().orEmpty()

        // Any PackageInstaller / PermissionController dialog mentioning Sentinel while Strict Lock
        // is enforced (e.g., launcher drag-to-uninstall dialog) is blocked unconditionally,
        // regardless of device locale or VPN state.
        if (isStrictAntiTamperEnforced && packageName in PACKAGE_INSTALLER_PACKAGES) {
            return GuardDecision.Block(
                source = BlockSource.ACCESSIBILITY_SETTINGS_TAMPER,
                matchedTarget = "Uninstall Protection",
                reason = "Strict Anti-Tamper Lock is active. Complete the Unlock Gauntlet inside Sentinel before uninstalling.",
                requireHomeAction = true,
            )
        }

        // When Strict Lock is OFF but Device Admin is still active (outside the 5-min unlock window),
        // guard specifically against deactivating Device Admin without completing the Gauntlet.
        if (!isStrictAntiTamperEnforced && isDeviceAdminGuardEnforced) {
            val isDeviceAdminScreen = (loweredClass.isNotEmpty() && DEVICE_ADMIN_CLASS_MARKERS.any { loweredClass.contains(it) }) ||
                loweredTexts.any { text -> DEVICE_ADMIN_ACTION_MARKERS.any { text.contains(it) } }
            return if (isDeviceAdminScreen) {
                GuardDecision.Block(
                    source = BlockSource.ACCESSIBILITY_SETTINGS_TAMPER,
                    matchedTarget = "Device Admin Protection",
                    reason = "Complete the Unlock Gauntlet inside Sentinel to deactivate Device Admin protection.",
                    requireHomeAction = true,
                )
            } else {
                GuardDecision.Allow
            }
        }

        val isTamperClass = loweredClass.isNotEmpty() && SETTINGS_TAMPER_CLASS_MARKERS.any { marker ->
            loweredClass.contains(marker)
        }
        val mentionsTamperControl = isTamperClass || loweredTexts.any { text ->
            SETTINGS_TAMPER_ACTION_MARKERS.any { marker -> text.contains(marker) }
        }
        return if (mentionsTamperControl) {
            GuardDecision.Block(
                source = BlockSource.ACCESSIBILITY_SETTINGS_TAMPER,
                matchedTarget = "Settings Anti-Tamper",
                reason = "Strict Lock is on. Finish the 9-step unlock inside Sentinel to change these settings.",
                requireHomeAction = true,
            )
        } else {
            GuardDecision.Allow
        }
    }

    private fun evaluateBrowser(
        loweredTexts: List<String>,
        blockedDomains: Set<String>,
    ): GuardDecision {
        for (text in loweredTexts) {
            if (!text.contains(".") || text.contains(" ")) continue
            if (DomainMatcher.isBlocked(text, blockedDomains)) {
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
