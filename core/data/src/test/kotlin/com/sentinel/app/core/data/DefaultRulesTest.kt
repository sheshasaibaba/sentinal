package com.sentinel.app.core.data

import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.repository.DefaultBlockRules
import com.sentinel.app.core.data.security.SecretHasher
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DefaultRulesTest {
    @Test
    fun `normalizes URLs and derives web domains for uninstalled apps`() {
        assertEquals("reddit.com", DefaultBlockRules.normalizeDomainPattern("  HTTPS://www.Reddit.com/r/all?top=1 "))
        assertEquals("*.reddit.com", DefaultBlockRules.normalizeDomainPattern("*.REDDIT.COM."))
        assertTrue(DefaultBlockRules.deriveDomainsForAppName("Reddit").contains("redd.it"))
        assertTrue(DefaultBlockRules.deriveDomainsForAppName("Discord").contains("discord.com"))
    }

    @Test
    fun `app limit remaining progress and credentials check work accurately`() {
        val limit = AppLimit("com.example", "Example", dailyLimitMinutes = 60, usedMinutesToday = 15, lastResetDate = "2026-12-18", isBlocked = false)
        assertEquals(45, limit.remainingMinutes)
        assertEquals(0.75f, limit.remainingProgress, 0.001f)

        val unconfigured = FocusShieldSettings()
        assertFalse(unconfigured.hasCredentialsConfigured)

        val configured = FocusShieldSettings(
            isStrictLockEnabled = true,
            passwordHash = SecretHasher.hash("focus"),
            patternHash = SecretHasher.hash(SecretHasher.patternToSecret(listOf(0, 1, 2, 5))),
            temporaryUnlockUntilElapsedMs = 5_000L,
        )
        assertTrue(configured.hasCredentialsConfigured)
        assertTrue(configured.verifyPassword("focus"))
        assertFalse(configured.verifyPassword("Focus"))
        assertTrue(configured.verifyPattern(listOf(0, 1, 2, 5)))
        assertFalse(configured.verifyPattern(listOf(5, 2, 1, 0)))
        // Inside 5-minute temporary unlock window -> anti-tamper paused
        assertTrue(configured.isInTemporaryUnlockWindow(nowElapsedMs = 4_000L))
        assertFalse(configured.isStrictAntiTamperEnforced(nowElapsedMs = 4_000L))
        // After window expires -> anti-tamper enforced again
        assertFalse(configured.isInTemporaryUnlockWindow(nowElapsedMs = 6_000L))
        assertTrue(configured.isStrictAntiTamperEnforced(nowElapsedMs = 6_000L))
    }

    @Test
    fun `temporary unlock window rejects stale pre-reboot deadlines`() {
        val staleDeadline = FocusShieldSettings(isStrictLockEnabled = true, temporaryUnlockUntilElapsedMs = 9_000_000_000L)
        // Deadline is far beyond one window from "now" -> must not be honoured.
        assertFalse(staleDeadline.isInTemporaryUnlockWindow(nowElapsedMs = 1_000L))
    }

    @Test
    fun `gauntlet lockout deadline honours active window and rejects expired or stale pre-reboot values`() {
        val active = FocusShieldSettings(gauntletLockedUntilElapsedMs = 25_000L)
        assertEquals(25_000L, active.effectiveGauntletLockoutUntil(nowElapsedMs = 10_000L))
        assertEquals(0L, active.effectiveGauntletLockoutUntil(nowElapsedMs = 30_000L))

        val stalePreReboot = FocusShieldSettings(gauntletLockedUntilElapsedMs = 9_000_000_000L)
        assertEquals(0L, stalePreReboot.effectiveGauntletLockoutUntil(nowElapsedMs = 1_000L))
    }

    @Test
    fun `secret hasher salts, verifies and supports legacy plain text`() {
        val a = SecretHasher.hash("hunter2")
        val b = SecretHasher.hash("hunter2")
        assertTrue(a != b)
        assertTrue(SecretHasher.verify("hunter2", a))
        assertFalse(SecretHasher.verify("hunter3", a))
        assertTrue(SecretHasher.verify("legacy", "legacy"))
        assertTrue(SecretHasher.needsRehash("legacy"))
        assertFalse(SecretHasher.needsRehash(a))
        assertFalse(SecretHasher.verify("", ""))
    }

    @Test
    fun `popular app presets include major social apps with exact package ids and domains`() {
        val names = DefaultBlockRules.popularApps.map { it.displayName }
        assertTrue("Facebook" in names)
        assertTrue("Instagram" in names)
        assertTrue("TikTok" in names)
        assertTrue("YouTube" in names)
        assertTrue("Reddit" in names)

        // Exact package resolution even when package name differs from display name
        assertTrue("com.zhiliaoapp.musically" in DefaultBlockRules.derivePackageNamesForAppName("TikTok"))
        assertTrue("com.facebook.katana" in DefaultBlockRules.derivePackageNamesForAppName("Facebook"))
        assertTrue("com.google.android.youtube" in DefaultBlockRules.derivePackageNamesForAppName("YouTube"))
        assertTrue("com.instagram.android" in DefaultBlockRules.derivePackageNamesForAppName("ig"))
        assertTrue("com.instagram.barcelona" in DefaultBlockRules.derivePackageNamesForAppName("Threads"))
        assertTrue("youtu.be" in DefaultBlockRules.deriveDomainsForAppName("YouTube"))
        assertTrue("fb.com" in DefaultBlockRules.deriveDomainsForAppName("Facebook"))
    }

    @Test
    fun `primaryDomainsForAppName returns user-facing domains for presets and custom apps`() {
        assertEquals(listOf("x.com", "twitter.com"), DefaultBlockRules.primaryDomainsForAppName("X / Twitter"))
        assertEquals(listOf("threads.net", "threads.com"), DefaultBlockRules.primaryDomainsForAppName("Threads"))
        assertEquals(listOf("instagram.com"), DefaultBlockRules.primaryDomainsForAppName("Instagram"))
        assertEquals(listOf("reddit.com"), DefaultBlockRules.primaryDomainsForAppName("Reddit"))
        assertEquals(listOf("myapp.com"), DefaultBlockRules.primaryDomainsForAppName("My App"))
        assertEquals(emptyList<String>(), DefaultBlockRules.primaryDomainsForAppName("a"))
    }
}
