package com.sentinel.app

import android.content.Context
import com.sentinel.app.core.blocker.accessibility.InstalledBrowserDetector
import com.sentinel.app.core.data.model.AppLimit
import com.sentinel.app.core.data.model.BlockLogEntry
import com.sentinel.app.core.data.model.BlockSource
import com.sentinel.app.core.data.model.BlockedTarget
import com.sentinel.app.core.data.model.BlockedTargetType
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.model.ResistedTargetStat
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.core.data.rewire.RewirePhase
import com.sentinel.app.core.data.rewire.RewireSchedule
import com.sentinel.app.ui.blocks.BlocksViewModel
import com.sentinel.app.ui.shield.ShieldViewModel
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RewireAndBlocksInteractionTest {

    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkObject(InstalledBrowserDetector)
        every { InstalledBrowserDetector.detectInstalledBrowsers(any()) } returns emptyList()
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(InstalledBrowserDetector)
        Dispatchers.resetMain()
    }

    private class InMemoryBlocklistRepo : BlocklistRepository {
        val targets = MutableStateFlow<List<BlockedTarget>>(emptyList())
        val websiteBlockCount = MutableStateFlow(0)
        val appBlockCount = MutableStateFlow(0)
        private var nextId = 1L

        override fun observeAppLimits(): Flow<List<AppLimit>> = MutableStateFlow(emptyList())
        override fun observeAllBlockedTargets(): Flow<List<BlockedTarget>> = targets
        override fun observeBlockedTargets(type: BlockedTargetType): Flow<List<BlockedTarget>> =
            targets.map { list -> list.filter { it.type == type } }

        override fun observeEnabledDomainPatterns(): Flow<Set<String>> = MutableStateFlow(emptySet())
        override fun observeEnabledKeywords(): Flow<Set<String>> = MutableStateFlow(emptySet())
        override fun observeRecentLogs(limit: Int): Flow<List<BlockLogEntry>> = MutableStateFlow(emptyList())
        override fun observeTodayBlockCount(startOfDayEpochMs: Long): Flow<Int> = MutableStateFlow(0)
        override fun observeWebsiteBlockCountSince(sinceEpochMs: Long): Flow<Int> = websiteBlockCount
        override fun observeAppBlockCountSince(sinceEpochMs: Long): Flow<Int> = appBlockCount
        override fun observeMostResistedTargets(sinceEpochMs: Long, limit: Int): Flow<List<ResistedTargetStat>> =
            MutableStateFlow(emptyList())

        override suspend fun seedDefaultsIfEmpty() = Unit
        override suspend fun setAppLimit(packageName: String, appName: String, dailyLimitMinutes: Int, usedMinutesToday: Int) = Unit
        override suspend fun syncDailyAppUsage(usageMinutesByPackage: Map<String, Int>, todayDate: String) = Unit
        override suspend fun deleteAppLimit(packageName: String) = Unit
        override suspend fun addBlockedTarget(rawValue: String, type: BlockedTargetType): Boolean {
            val clean = rawValue.trim()
            if (targets.value.any { it.value.equals(clean, ignoreCase = true) && it.type == type }) return false
            targets.value = targets.value + BlockedTarget(nextId++, clean, type, System.currentTimeMillis())
            return true
        }

        override suspend fun deleteBlockedTarget(id: Long) {
            targets.value = targets.value.filterNot { it.id == id }
        }

        override suspend fun recordBlockEvent(target: String, source: BlockSource) = Unit
        override suspend fun clearRecentLogDetails() = Unit
        override suspend fun clearLogs() = Unit
    }

    @Test
    fun `Quick-blocking popular app adds both app target and primary website to Websites list`() = runTest {
        val blocklistRepo = InMemoryBlocklistRepo()
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { settings } returns MutableStateFlow(FocusShieldSettings(isStrictLockEnabled = false))
        }
        val rewireRepo = mockk<RewireRepository>(relaxed = true) {
            every { enabledSchedules } returns MutableStateFlow(emptyList())
        }
        val mockContext = mockk<Context>(relaxed = true)

        val vm = BlocksViewModel(mockContext, blocklistRepo, rewireRepo, settingsRepo)
        vm.addUninstalledApp("Reddit")
        advanceUntilIdle()

        val state = vm.uiState.first { it.uninstalledApps.isNotEmpty() }
        assertTrue(state.uninstalledApps.any { it.value == "Reddit" })
        assertTrue(state.websites.any { it.value == "reddit.com" })
    }

    @Test
    fun `ShieldViewModel exposes separate weekly website and app counts plus active Rewire summary`() = runTest {
        val blocklistRepo = InMemoryBlocklistRepo().apply {
            websiteBlockCount.value = 14
            appBlockCount.value = 5
        }
        val settingsRepo = mockk<SettingsRepository>(relaxed = true) {
            every { settings } returns MutableStateFlow(FocusShieldSettings(isStrictLockEnabled = true))
        }
        val rewireRepo = mockk<RewireRepository>(relaxed = true) {
            every { enabledSchedules } returns MutableStateFlow(
                listOf(
                    RewireSchedule(
                        targetId = "app:com.instagram.android",
                        displayName = "Instagram",
                        packageName = "com.instagram.android",
                        phase = RewirePhase.PHASE_2,
                    ),
                ),
            )
        }

        val vm = ShieldViewModel(
            settingsRepository = settingsRepo,
            blocklistRepository = blocklistRepo,
            rewireRepository = rewireRepo,
            vpnRunningFlow = MutableStateFlow(false),
            accessibilityRunningFlow = MutableStateFlow(true),
        )
        advanceUntilIdle()

        val state = vm.uiState.first { it.isSettingsLoaded }
        assertEquals(14, state.weeklyWebsiteBlockCount)
        assertEquals(5, state.weeklyAppBlockCount)
        assertEquals(1, state.activeRewireCount)
        assertEquals(2, state.activeRewireMaxPhase)
        assertTrue(state.settings.isStrictLockEnabled)
    }
}
