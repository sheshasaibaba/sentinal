package com.sentinel.app

import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockLogEntry
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.BlockedTarget
import com.sentinel.app.core.data.model.BlockedTargetType
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.model.ResistedTargetStat
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import io.mockk.every
import com.sentinel.app.ui.apps.AppsViewModel
import com.sentinel.app.ui.gauntlet.isSingleCharManualEdit
import com.sentinel.app.ui.shield.ShieldViewModel
import com.sentinel.app.util.InstalledAppInfo
import com.sentinel.app.util.InstalledAppsProvider
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SentinelAppHardeningTest {

    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `isSingleCharManualEdit blocks select-all clipboard strip paste while allowing manual typing`() {
        assertTrue(isSingleCharManualEdit("", "a"))
        assertTrue(isSingleCharManualEdit("abc", "abcd"))
        assertTrue(isSingleCharManualEdit("abcd", "abc")) // backspace
        assertTrue(isSingleCharManualEdit("abcd", "")) // clear all
        assertTrue(isSingleCharManualEdit("ab", "axb")) // single char insert in middle

        // Multi-char paste into empty field
        assertFalse(isSingleCharManualEdit("", "password"))
        // Select-all + Gboard clipboard strip paste of same/shorter length (defeats length-diff check)
        assertFalse(isSingleCharManualEdit("xxxx", "pass"))
        assertFalse(isSingleCharManualEdit("abcdef", "secret"))
    }

    @Test
    fun `ShieldViewModel persists Gauntlet failures and triggers lockout after 5 attempts`() = runTest {
        val settingsRepo = FakeSettingsRepository()
        val blocklistRepo = FakeBlocklistRepository()
        val rewireRepo = mockk<RewireRepository>(relaxed = true) {
            every { enabledSchedules } returns MutableStateFlow(emptyList())
        }
        val vm = ShieldViewModel(
            settingsRepository = settingsRepo,
            blocklistRepository = blocklistRepo,
            rewireRepository = rewireRepo,
            vpnRunningFlow = MutableStateFlow(false),
            accessibilityRunningFlow = MutableStateFlow(true),
        )

        val loaded = vm.uiState.first { it.isSettingsLoaded }
        assertTrue(loaded.isSettingsLoaded)
        assertEquals(0, loaded.settings.gauntletFailedAttempts)

        repeat(4) {
            vm.recordGauntletFailedAttempt(maxAttempts = 5, lockoutDurationMs = 30_000L)
        }
        advanceUntilIdle()
        assertEquals(4, settingsRepo.settingsFlow.value.gauntletFailedAttempts)
        assertEquals(0L, settingsRepo.settingsFlow.value.gauntletLockedUntilElapsedMs)

        // 5th attempt triggers lockout and resets counter
        vm.recordGauntletFailedAttempt(maxAttempts = 5, lockoutDurationMs = 30_000L)
        advanceUntilIdle()
        assertEquals(0, settingsRepo.settingsFlow.value.gauntletFailedAttempts)
        assertTrue(settingsRepo.settingsFlow.value.gauntletLockedUntilElapsedMs > 0L)

        vm.resetGauntletFailedAttempts()
        advanceUntilIdle()
        assertEquals(0L, settingsRepo.settingsFlow.value.gauntletLockedUntilElapsedMs)
    }

    @Test
    fun `AppsViewModel filters by query and sorts limited apps first`() = runTest {
        val settingsRepo = FakeSettingsRepository()
        val blocklistRepo = FakeBlocklistRepository()
        blocklistRepo.limitsFlow.value = listOf(
            AppLimit("com.zhiliaoapp.musically", "TikTok", 15, 0, "2026-12-20", false),
        )
        val appsProvider = mockk<InstalledAppsProvider>()
        coEvery { appsProvider.loadLaunchableApps(any()) } returns listOf(
            InstalledAppInfo("com.android.calculator2", "Calculator", null),
            InstalledAppInfo("com.zhiliaoapp.musically", "TikTok", null),
            InstalledAppInfo("com.instagram.android", "Instagram", null),
        )

        val rewireRepo = mockk<RewireRepository>(relaxed = true) {
            every { enabledSchedules } returns MutableStateFlow(emptyList())
        }
        val vm = AppsViewModel(blocklistRepo, rewireRepo, settingsRepo, appsProvider)
        advanceUntilIdle()

        val allApps = vm.uiState.first { !it.isLoading }
        assertEquals(3, allApps.apps.size)
        // Limited app (TikTok) sorts ahead of alphabetical Calculator/Instagram
        assertEquals("TikTok", allApps.apps.first().app.appName)

        vm.updateSearchQuery("insta")
        advanceUntilIdle()
        val filtered = vm.uiState.first { it.searchQuery == "insta" }
        assertEquals(1, filtered.apps.size)
        assertEquals("Instagram", filtered.apps.single().app.appName)
    }

    private class FakeSettingsRepository : SettingsRepository {
        val settingsFlow = MutableStateFlow(FocusShieldSettings(onboardingCompleted = true))
        override val settings: Flow<FocusShieldSettings> = settingsFlow
        private var fakeElapsed = 10_000L

        override suspend fun setStrictLockEnabled(enabled: Boolean) {
            settingsFlow.value = settingsFlow.value.copy(isStrictLockEnabled = enabled)
        }
        override suspend fun saveCredentials(masterPassword: String, unlockPattern: List<Int>, recoveryKey: String?) {}
        override suspend fun setMotivationNote(note: String) {}
        override suspend fun setVpnEnabled(enabled: Boolean) {}
        override suspend fun setDisclosureAccepted(accepted: Boolean) {}
        override suspend fun completeOnboarding(masterPassword: String?, unlockPattern: List<Int>?, recoveryKey: String?, includeSudokuInGauntlet: Boolean) {}
        override suspend fun grantTemporaryUnlockWindow(durationMs: Long) {}
        override suspend fun setGauntletLockedUntil(untilElapsedMs: Long) {
            settingsFlow.value = settingsFlow.value.copy(gauntletLockedUntilElapsedMs = untilElapsedMs)
        }
        override suspend fun recordGauntletFailedAttempt(maxAttempts: Int, lockoutDurationMs: Long): Long {
            val next = settingsFlow.value.gauntletFailedAttempts + 1
            return if (next >= maxAttempts) {
                val deadline = fakeElapsed + lockoutDurationMs
                settingsFlow.value = settingsFlow.value.copy(
                    gauntletFailedAttempts = 0,
                    gauntletLockedUntilElapsedMs = deadline,
                )
                deadline
            } else {
                settingsFlow.value = settingsFlow.value.copy(gauntletFailedAttempts = next)
                0L
            }
        }
        override suspend fun resetGauntletFailedAttempts() {
            settingsFlow.value = settingsFlow.value.copy(gauntletFailedAttempts = 0, gauntletLockedUntilElapsedMs = 0L)
        }
        override suspend fun hasSeededDefaults(): Boolean = true
        override suspend fun markDefaultsSeeded() {}
        override suspend fun addCustomBrowser(packageName: String) {}
        override suspend fun removeCustomBrowser(packageName: String) {}
        override suspend fun setBlockUnsupportedBrowsers(enabled: Boolean) {}
        override suspend fun setAdultContentBlockEnabled(enabled: Boolean) {}
        override suspend fun setAllowPublicDnsFallback(enabled: Boolean) {
            settingsFlow.value = settingsFlow.value.copy(allowPublicDnsFallback = enabled)
        }
        override suspend fun startRecoveryTimer() {}
        override suspend fun checkpointRecoveryTimer() {}
        override suspend fun updateSchedule(schedule: FocusSchedule) {}
        override suspend fun migrateLegacyCredentials() {}
    }

    private class FakeBlocklistRepository : BlocklistRepository {
        val limitsFlow = MutableStateFlow<List<AppLimit>>(emptyList())
        override fun observeAppLimits(): Flow<List<AppLimit>> = limitsFlow
        override fun observeBlockedTargets(type: BlockedTargetType): Flow<List<BlockedTarget>> = MutableStateFlow(emptyList())
        override fun observeAllBlockedTargets(): Flow<List<BlockedTarget>> = MutableStateFlow(emptyList())
        override fun observeEnabledDomainPatterns(): Flow<Set<String>> = MutableStateFlow(emptySet())
        override fun observeEnabledKeywords(): Flow<Set<String>> = MutableStateFlow(emptySet())
        override fun observeRecentLogs(limit: Int): Flow<List<BlockLogEntry>> = MutableStateFlow(emptyList())
        override fun observeTodayBlockCount(startOfDayEpochMs: Long): Flow<Int> = MutableStateFlow(0)
        override fun observeMostResistedTargets(sinceEpochMs: Long, limit: Int): Flow<List<ResistedTargetStat>> = MutableStateFlow(emptyList())
        override suspend fun seedDefaultsIfEmpty() {}
        override suspend fun setAppLimit(packageName: String, appName: String, dailyLimitMinutes: Int, usedMinutesToday: Int) {}
        override suspend fun syncDailyAppUsage(usageMinutesByPackage: Map<String, Int>, todayDate: String) {}
        override suspend fun deleteAppLimit(packageName: String) {}
        override suspend fun addBlockedTarget(rawValue: String, type: BlockedTargetType): Boolean = true
        override suspend fun deleteBlockedTarget(id: Long) {}
        override suspend fun recordBlockEvent(target: String, source: BlockSource) {}
        override suspend fun clearRecentLogDetails() {}
        override suspend fun clearLogs() {}
    }
}
