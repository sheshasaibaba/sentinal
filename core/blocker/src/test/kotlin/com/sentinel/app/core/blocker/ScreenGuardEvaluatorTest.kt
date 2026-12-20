package com.sentinel.app.core.blocker

import com.sentinel.app.core.blocker.accessibility.GuardAction
import com.sentinel.app.core.blocker.accessibility.GuardDecision
import com.sentinel.app.core.blocker.accessibility.ScreenGuardEvaluator
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScreenGuardEvaluatorTest {

    private val domains = setOf("reddit.com", "redd.it", "x.com")
    private val keywords = setOf("reddit", "com.reddit.frontpage")

    @Test
    fun `blocks installed app when daily limit hits 0 or is set to 0m`() {
        val limits = mapOf(
            "com.instagram.android" to AppLimit(
                packageName = "com.instagram.android",
                appName = "Instagram",
                dailyLimitMinutes = 30,
                usedMinutesToday = 30,
                lastResetDate = "2026-12-18",
                isBlocked = true,
            ),
            "com.spotify.music" to AppLimit(
                packageName = "com.spotify.music",
                appName = "Spotify",
                dailyLimitMinutes = 60,
                usedMinutesToday = 10,
                lastResetDate = "2026-12-18",
                isBlocked = false,
            ),
        )

        val blocked = ScreenGuardEvaluator.evaluate(
            packageName = "com.instagram.android",
            visibleTexts = emptyList(),
            blockedDomains = domains,
            blockedKeywords = keywords,
            appLimitsByPackage = limits,
        )
        assertTrue(blocked is GuardDecision.Block)
        assertEquals(BlockSource.APP_TIMER, (blocked as GuardDecision.Block).source)
        assertEquals("Instagram", blocked.matchedTarget)

        val allowed = ScreenGuardEvaluator.evaluate(
            packageName = "com.spotify.music",
            visibleTexts = emptyList(),
            blockedDomains = domains,
            blockedKeywords = keywords,
            appLimitsByPackage = limits,
        )
        assertEquals(GuardDecision.Allow, allowed)
    }

    @Test
    fun `Play Store is never scanned or falsely blocked even when Reddit appears on screen`() {
        val decision = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.PLAY_STORE_PACKAGE,
            visibleTexts = listOf("Reddit", "Reddit Inc.", "Install", "4.6 ★"),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isStrictAntiTamperEnforced = true,
            isProtectionActive = true,
        )
        assertEquals(GuardDecision.Allow, decision)
    }

    @Test
    fun `when Shield protection is off, blocked apps and websites are allowed freely`() {
        val redditApp = ScreenGuardEvaluator.evaluate(
            packageName = "com.reddit.frontpage",
            visibleTexts = emptyList(),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isProtectionActive = false,
        )
        assertEquals(GuardDecision.Allow, redditApp)

        val redditWeb = ScreenGuardEvaluator.evaluate(
            packageName = "com.android.chrome",
            visibleTexts = listOf("https://reddit.com/r/android"),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isProtectionActive = false,
        )
        assertEquals(GuardDecision.Allow, redditWeb)
    }

    @Test
    fun `ordinary Sentinel App Info is allowed while Device Admin deactivation and PackageInstaller use BACK_AND_NOTIFY`() {
        val ordinaryAppInfo = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("App info", "Sentinel", "Archive", "Uninstall", "Force stop"),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isStrictAntiTamperEnforced = true,
            eventClassName = "com.android.settings.spa.SpaActivity",
        )
        assertEquals(GuardDecision.Allow, ordinaryAppInfo)

        val pkgInstaller = ScreenGuardEvaluator.evaluate(
            packageName = "com.google.android.packageinstaller",
            visibleTexts = listOf("Sentinel", "Do you want to uninstall this app?", "Cancel", "OK"),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isStrictAntiTamperEnforced = true,
        )
        assertTrue(pkgInstaller is GuardDecision.Block)
        val pkgBlock = pkgInstaller as GuardDecision.Block
        assertEquals(GuardAction.BACK_AND_NOTIFY, pkgBlock.action)
        assertFalse(pkgBlock.requireHomeAction)
    }

    @Test
    fun `blocks browser address bar navigating to blocked domain across major browsers`() {
        val blocked = ScreenGuardEvaluator.evaluate(
            packageName = "com.brave.browser",
            visibleTexts = listOf("https://old.reddit.com/r/kotlin"),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isStrictAntiTamperEnforced = true,
        )
        assertTrue(blocked is GuardDecision.Block)
        assertFalse((blocked as GuardDecision.Block).requireHomeAction)
        assertEquals(BlockSource.ACCESSIBILITY_BROWSER, blocked.source)

        val allowed = ScreenGuardEvaluator.evaluate(
            packageName = "com.android.chrome",
            visibleTexts = listOf("https://developer.android.com/jetpack/compose"),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isStrictAntiTamperEnforced = true,
        )
        assertEquals(GuardDecision.Allow, allowed)
    }

    @Test
    fun `foreground blocked app shows overlay directly without pressing home`() {
        val decision = ScreenGuardEvaluator.evaluate(
            packageName = "com.reddit.frontpage",
            visibleTexts = emptyList(),
            blockedDomains = domains,
            blockedKeywords = keywords,
            isStrictAntiTamperEnforced = true,
        )
        assertTrue(decision is GuardDecision.Block)
        assertFalse((decision as GuardDecision.Block).requireHomeAction)
    }

    @Test
    fun `blocks popular social apps by derived package id including TikTok and YouTube`() {
        val expandedKeywords = setOf(
            "tiktok",
            "com.zhiliaoapp.musically",
            "youtube",
            "com.google.android.youtube",
            "facebook",
            "com.facebook.katana",
        )

        val tiktok = ScreenGuardEvaluator.evaluate(
            packageName = "com.zhiliaoapp.musically",
            visibleTexts = emptyList(),
            blockedDomains = domains,
            blockedKeywords = expandedKeywords,
        )
        assertTrue(tiktok is GuardDecision.Block)
        assertFalse((tiktok as GuardDecision.Block).requireHomeAction)

        val youtube = ScreenGuardEvaluator.evaluate(
            packageName = "com.google.android.youtube",
            visibleTexts = emptyList(),
            blockedDomains = domains,
            blockedKeywords = expandedKeywords,
        )
        assertTrue(youtube is GuardDecision.Block)
    }

    @Test
    fun `blocks blocked domains opened inside Gmail, Discord, or Telegram in-app browsers without false positives`() {
        // Opening a reddit.com link in Gmail / Discord in-app browser URL bar -> blocked
        val gmailCustomTab = ScreenGuardEvaluator.evaluate(
            packageName = "com.google.android.gm",
            visibleTexts = listOf("old.reddit.com"),
            blockedDomains = domains,
            blockedKeywords = keywords,
        )
        assertTrue(gmailCustomTab is GuardDecision.Block)
        assertEquals(BlockSource.ACCESSIBILITY_BROWSER, (gmailCustomTab as GuardDecision.Block).source)

        val discordCustomTab = ScreenGuardEvaluator.evaluate(
            packageName = "com.discord",
            visibleTexts = listOf("https://x.com/trending"),
            blockedDomains = domains,
            blockedKeywords = keywords,
        )
        assertTrue(discordCustomTab is GuardDecision.Block)

        // Normal Discord chat (no URL-bar nodes returned) -> allowed
        val normalChat = ScreenGuardEvaluator.evaluate(
            packageName = "com.discord",
            visibleTexts = emptyList(),
            blockedDomains = domains,
            blockedKeywords = keywords,
        )
        assertEquals(GuardDecision.Allow, normalChat)

        // Chrome Custom Tabs origin view ID is always included
        assertTrue("com.android.chrome:id/origin" in ScreenGuardEvaluator.urlBarViewIds("com.google.android.gm"))
    }

    @Test
    fun `package keyword matching uses exact or dot-delimited segments to avoid false positives`() {
        val shortKeyword = setOf("red")

        // "red" must NOT match com.adobe.reader (substring inside "reader")
        val reader = ScreenGuardEvaluator.evaluate(
            packageName = "com.adobe.reader",
            visibleTexts = emptyList(),
            blockedDomains = emptySet(),
            blockedKeywords = shortKeyword,
        )
        assertEquals(GuardDecision.Allow, reader)

        // "reddit" matches dot-delimited segment in com.reddit.frontpage
        val reddit = ScreenGuardEvaluator.evaluate(
            packageName = "com.reddit.frontpage",
            visibleTexts = emptyList(),
            blockedDomains = emptySet(),
            blockedKeywords = setOf("reddit"),
        )
        assertTrue(reddit is GuardDecision.Block)
    }

    @Test
    fun `browser urlBarViewIds is strictly scoped per browser family`() {
        assertTrue(ScreenGuardEvaluator.urlBarViewIds("com.android.chrome").size <= 2)
        assertTrue(ScreenGuardEvaluator.urlBarViewIds("org.mozilla.firefox").size <= 2)
        assertTrue(ScreenGuardEvaluator.urlBarViewIds("com.duckduckgo.mobile.android").size == 1)
        assertTrue(ScreenGuardEvaluator.urlBarViewIds("com.sec.android.app.sbrowser").size <= 2)
        assertTrue(ScreenGuardEvaluator.urlBarViewIds("com.google.android.gm").size <= 3)
    }

    @Test
    fun `locale-independent Device Admin and Accessibility toggle class names trigger BACK_AND_NOTIFY`() {
        // Simulated Spanish Device Admin deactivation screen for Sentinel
        val spanishDeviceAdmin = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Aplicación de administración de dispositivos", "Sentinel", "Desactivar y desinstalar"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            eventClassName = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
        )
        assertTrue(spanishDeviceAdmin is GuardDecision.Block)
        assertEquals(GuardAction.BACK_AND_NOTIFY, (spanishDeviceAdmin as GuardDecision.Block).action)
        assertFalse(spanishDeviceAdmin.requireHomeAction)

        // Accessibility service toggle screen for Sentinel
        val accessibilityToggle = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Sentinel", "Use Sentinel"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            eventClassName = "com.android.settings.accessibility.ToggleAccessibilityServicePreferenceFragment",
        )
        assertTrue(accessibilityToggle is GuardDecision.Block)
        assertEquals(GuardAction.BACK_AND_NOTIFY, (accessibilityToggle as GuardDecision.Block).action)
        assertFalse(accessibilityToggle.requireHomeAction)
    }

    @Test
    fun `device admin deactivation stays guarded after strict lock is off once 5-min unlock expires`() {
        val deviceAdminScreen = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Sentinel", "Deactivate this device admin app"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = false,
            eventClassName = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
            isDeviceAdminGuardEnforced = true,
        )
        assertTrue(deviceAdminScreen is GuardDecision.Block)
        assertEquals(GuardAction.BACK_AND_NOTIFY, (deviceAdminScreen as GuardDecision.Block).action)
        assertFalse(deviceAdminScreen.requireHomeAction)

        // During the 5-min temporary unlock window (isDeviceAdminGuardEnforced = false), deactivation is allowed
        val duringTempUnlock = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Sentinel", "Deactivate this device admin app"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = false,
            eventClassName = "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
            isDeviceAdminGuardEnforced = false,
        )
        assertEquals(GuardDecision.Allow, duringTempUnlock)
    }

    @Test
    fun `user-added custom browser blocks listed websites and allows safe sites`() {
        val customPkg = "mark.via.gp"
        val blocked = ScreenGuardEvaluator.evaluate(
            packageName = customPkg,
            visibleTexts = listOf("old.reddit.com"),
            blockedDomains = setOf("reddit.com"),
            blockedKeywords = emptySet(),
            customBrowserPackages = setOf(customPkg),
        )
        assertTrue(blocked is GuardDecision.Block)
        assertEquals(BlockSource.ACCESSIBILITY_BROWSER, (blocked as GuardDecision.Block).source)

        val allowed = ScreenGuardEvaluator.evaluate(
            packageName = customPkg,
            visibleTexts = listOf("developer.android.com"),
            blockedDomains = setOf("reddit.com"),
            blockedKeywords = emptySet(),
            customBrowserPackages = setOf(customPkg),
        )
        assertEquals(GuardDecision.Allow, allowed)
    }

    @Test
    fun `blockUnsupportedBrowsers blocks unlisted browsers until added to customBrowserPackages`() {
        val unlistedBrowser = "mark.via.gp"
        val detected = setOf("com.android.chrome", unlistedBrowser)

        val blocked = ScreenGuardEvaluator.evaluate(
            packageName = unlistedBrowser,
            visibleTexts = emptyList(),
            blockedDomains = setOf("reddit.com"),
            blockedKeywords = emptySet(),
            detectedInstalledBrowsers = detected,
            blockUnsupportedBrowsers = true,
        )
        assertTrue(blocked is GuardDecision.Block)
        assertEquals(ScreenGuardEvaluator.UNSUPPORTED_BROWSER_TARGET, (blocked as GuardDecision.Block).matchedTarget)

        // Built-in Chrome is allowed
        val chromeAllowed = ScreenGuardEvaluator.evaluate(
            packageName = "com.android.chrome",
            visibleTexts = listOf("developer.android.com"),
            blockedDomains = setOf("reddit.com"),
            blockedKeywords = emptySet(),
            detectedInstalledBrowsers = detected,
            blockUnsupportedBrowsers = true,
        )
        assertEquals(GuardDecision.Allow, chromeAllowed)

        // Once added to customBrowserPackages, the unlisted browser is allowed for safe sites
        val customAllowed = ScreenGuardEvaluator.evaluate(
            packageName = unlistedBrowser,
            visibleTexts = listOf("developer.android.com"),
            blockedDomains = setOf("reddit.com"),
            blockedKeywords = emptySet(),
            customBrowserPackages = setOf(unlistedBrowser),
            detectedInstalledBrowsers = detected,
            blockUnsupportedBrowsers = true,
        )
        assertEquals(GuardDecision.Allow, customAllowed)
    }

    @Test
    fun `package installer uninstall dialog for Sentinel uses BACK_AND_NOTIFY when strict lock is on`() {
        val uninstallDialog = ScreenGuardEvaluator.evaluate(
            packageName = "com.google.android.packageinstaller",
            visibleTexts = listOf("Sentinel", "Do you want to uninstall this app?", "Cancel", "OK"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            eventClassName = "com.android.packageinstaller.UninstallAlertDialogFragment",
        )
        assertTrue(uninstallDialog is GuardDecision.Block)
        assertEquals(BlockSource.ACCESSIBILITY_SETTINGS_TAMPER, (uninstallDialog as GuardDecision.Block).source)
        assertEquals(GuardAction.BACK_AND_NOTIFY, uninstallDialog.action)
        assertFalse(uninstallDialog.requireHomeAction)
    }

    @Test
    fun `localized package installer dialog mentioning Sentinel uses BACK_AND_NOTIFY under strict lock`() {
        val localizedDialog = ScreenGuardEvaluator.evaluate(
            packageName = "com.android.packageinstaller",
            visibleTexts = listOf("Sentinel", "¿Quieres desinstalar esta aplicación?", "Cancelar", "Aceptar"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
        )
        assertTrue(localizedDialog is GuardDecision.Block)
        assertEquals(GuardAction.BACK_AND_NOTIFY, (localizedDialog as GuardDecision.Block).action)
        assertFalse(localizedDialog.requireHomeAction)
    }

    @Test
    fun `uninstalling an unrelated app is allowed while strict lock is on`() {
        val otherAppDialog = ScreenGuardEvaluator.evaluate(
            packageName = "com.google.android.packageinstaller",
            visibleTexts = listOf("Calculator", "Do you want to uninstall this app?", "Cancel", "OK"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
        )
        assertEquals(GuardDecision.Allow, otherAppDialog)
    }

    @Test
    fun `uninstalling Sentinel is allowed when strict lock is off or during temporary unlock`() {
        val allowed = ScreenGuardEvaluator.evaluate(
            packageName = "com.google.android.packageinstaller",
            visibleTexts = listOf("Sentinel", "Do you want to uninstall this app?", "Cancel", "OK"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = false,
            isDeviceAdminGuardEnforced = false,
        )
        assertEquals(GuardDecision.Allow, allowed)
    }

    @Test
    fun `permission controller tampering with Sentinel uses BACK_AND_NOTIFY under strict lock`() {
        val permScreen = ScreenGuardEvaluator.evaluate(
            packageName = "com.google.android.permissioncontroller",
            visibleTexts = listOf("App permissions", "Sentinel", "Notifications"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
        )
        assertTrue(permScreen is GuardDecision.Block)
        assertEquals(GuardAction.BACK_AND_NOTIFY, (permScreen as GuardDecision.Block).action)
        assertFalse(permScreen.requireHomeAction)
    }

    @Test
    fun `Android 15 Deactivate and uninstall Device Admin screen uses BACK_AND_NOTIFY when strict lock is on`() {
        val deactivateAndUninstall = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Device admin apps", "Sentinel", "Deactivate & uninstall"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            isDeviceAdminGuardEnforced = true,
        )
        assertTrue(deactivateAndUninstall is GuardDecision.Block)
        assertEquals(GuardAction.BACK_AND_NOTIFY, (deactivateAndUninstall as GuardDecision.Block).action)
        assertFalse(deactivateAndUninstall.requireHomeAction)
    }
}
