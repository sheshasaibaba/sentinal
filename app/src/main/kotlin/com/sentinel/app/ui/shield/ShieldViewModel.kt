package com.sentinel.app.ui.shield

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sentinel.app.core.data.model.BlockLogEntry
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.model.ResistedTargetStat
import com.sentinel.app.core.data.model.ThemeMode
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.core.data.rewire.RewireSchedule
import com.sentinel.app.util.SystemPermissionsStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

@Immutable
data class ShieldUiState(
    val isSettingsLoaded: Boolean = false,
    val settings: FocusShieldSettings = FocusShieldSettings(),
    val permissions: SystemPermissionsStatus = SystemPermissionsStatus(),
    val todayBlockCount: Int = 0,
    val weeklyBlockCount: Int = 0,
    val weeklyWebsiteBlockCount: Int = 0,
    val weeklyAppBlockCount: Int = 0,
    val totalActiveRules: Int = 0,
    val focusStreakDays: Int = 0,
    val activeScheduleName: String? = null,
    val mostResistedTargets: List<ResistedTargetStat> = emptyList(),
    val recentBlockLogs: List<BlockLogEntry> = emptyList(),
    val activeRewireCount: Int = 0,
    val activeRewireMaxPhase: Int = 0,
)

class ShieldViewModel(
    private val settingsRepository: SettingsRepository,
    private val blocklistRepository: BlocklistRepository,
    rewireRepository: RewireRepository,
    vpnRunningFlow: StateFlow<Boolean>,
    accessibilityRunningFlow: StateFlow<Boolean>,
) : ViewModel() {

    private val systemPermissionsFlow = MutableStateFlow(SystemPermissionsStatus())
    private val startOfDayFlow = MutableStateFlow(computeStartOfDayEpochMs())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val todayBlockCountFlow = startOfDayFlow.flatMapLatest { sinceMs ->
        blocklistRepository.observeTodayBlockCount(sinceMs)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val weeklyBlockCountFlow = startOfDayFlow.flatMapLatest { todayStart ->
        blocklistRepository.observeTodayBlockCount((todayStart - SEVEN_DAYS_MS).coerceAtLeast(0L))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val weeklyWebsiteBlockCountFlow = startOfDayFlow.flatMapLatest { todayStart ->
        blocklistRepository.observeWebsiteBlockCountSince((todayStart - SEVEN_DAYS_MS).coerceAtLeast(0L))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val weeklyAppBlockCountFlow = startOfDayFlow.flatMapLatest { todayStart ->
        blocklistRepository.observeAppBlockCountSince((todayStart - SEVEN_DAYS_MS).coerceAtLeast(0L))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val mostResistedFlow = startOfDayFlow.flatMapLatest { todayStart ->
        blocklistRepository.observeMostResistedTargets(
            sinceEpochMs = (todayStart - SEVEN_DAYS_MS).coerceAtLeast(0L),
            limit = 4,
        )
    }

    val uiState: StateFlow<ShieldUiState> = combine(
        settingsRepository.settings,
        systemPermissionsFlow,
        vpnRunningFlow,
        accessibilityRunningFlow,
        todayBlockCountFlow,
        weeklyBlockCountFlow,
        blocklistRepository.observeAllBlockedTargets(),
        mostResistedFlow,
        blocklistRepository.observeRecentLogs(limit = 10),
        rewireRepository.enabledSchedules,
        weeklyWebsiteBlockCountFlow,
        weeklyAppBlockCountFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val settings = values[0] as FocusShieldSettings
        val sysPerms = values[1] as SystemPermissionsStatus
        val vpnRunning = values[2] as Boolean
        val a11yRunning = values[3] as Boolean
        val todayCount = values[4] as Int
        val weeklyCount = values[5] as Int
        val targets = values[6] as List<*>
        @Suppress("UNCHECKED_CAST")
        val resisted = values[7] as List<ResistedTargetStat>
        @Suppress("UNCHECKED_CAST")
        val recentLogs = values[8] as List<BlockLogEntry>
        @Suppress("UNCHECKED_CAST")
        val rewireSchedules = values[9] as List<RewireSchedule>
        val weeklyWebCount = values[10] as Int
        val weeklyAppCount = values[11] as Int

        ShieldUiState(
            isSettingsLoaded = true,
            settings = settings,
            permissions = sysPerms.copy(
                vpnRunning = vpnRunning,
                accessibilityGranted = sysPerms.accessibilityGranted || a11yRunning,
            ),
            todayBlockCount = todayCount,
            weeklyBlockCount = weeklyCount,
            weeklyWebsiteBlockCount = weeklyWebCount,
            weeklyAppBlockCount = weeklyAppCount,
            totalActiveRules = targets.size,
            focusStreakDays = settings.focusStreakDays(),
            activeScheduleName = settings.activeSchedule()?.name,
            mostResistedTargets = resisted,
            recentBlockLogs = recentLogs,
            activeRewireCount = rewireSchedules.size,
            activeRewireMaxPhase = rewireSchedules.maxOfOrNull { it.phase.level } ?: 0,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ShieldUiState(),
    )

    fun refreshPermissions(status: SystemPermissionsStatus) {
        systemPermissionsFlow.value = status
        val latestMidnight = computeStartOfDayEpochMs()
        if (startOfDayFlow.value != latestMidnight) {
            startOfDayFlow.value = latestMidnight
        }
    }

    fun completeOnboarding(
        masterPassword: String?,
        unlockPattern: List<Int>?,
        recoveryKey: String? = null,
        includeSudokuInGauntlet: Boolean = false,
    ) {
        viewModelScope.launch {
            settingsRepository.completeOnboarding(
                masterPassword = masterPassword,
                unlockPattern = unlockPattern,
                recoveryKey = recoveryKey,
                includeSudokuInGauntlet = includeSudokuInGauntlet,
            )
        }
    }

    fun saveCredentials(password: String, pattern: List<Int>, recoveryKey: String? = null) {
        viewModelScope.launch {
            settingsRepository.saveCredentials(password, pattern, recoveryKey)
        }
    }

    fun saveCredentialsAndEnableLock(password: String, pattern: List<Int>, recoveryKey: String? = null) {
        viewModelScope.launch {
            settingsRepository.saveCredentials(password, pattern, recoveryKey)
            settingsRepository.setStrictLockEnabled(true)
        }
    }

    fun startRecoveryTimer() {
        viewModelScope.launch {
            settingsRepository.startRecoveryTimer()
        }
    }

    fun checkpointRecoveryTimer() {
        viewModelScope.launch {
            settingsRepository.checkpointRecoveryTimer()
        }
    }

    fun setStrictLockEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setStrictLockEnabled(enabled)
        }
    }

    fun updateSchedule(schedule: FocusSchedule) {
        viewModelScope.launch {
            settingsRepository.updateSchedule(schedule)
        }
    }

    fun saveMotivationNote(note: String) {
        viewModelScope.launch {
            settingsRepository.setMotivationNote(note)
        }
    }

    fun setVpnEnabledPref(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setVpnEnabled(enabled)
        }
    }

    fun setAllowPublicDnsFallback(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAllowPublicDnsFallback(enabled)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun clearRecentBlockDetails() {
        viewModelScope.launch {
            blocklistRepository.clearRecentLogDetails()
        }
    }

    fun grantTemporaryUnlockWindow() {
        viewModelScope.launch {
            settingsRepository.grantTemporaryUnlockWindow()
        }
    }

    fun recordGauntletLockout(untilElapsedMs: Long) {
        viewModelScope.launch {
            settingsRepository.setGauntletLockedUntil(untilElapsedMs)
        }
    }

    fun recordGauntletFailedAttempt(maxAttempts: Int, lockoutDurationMs: Long) {
        viewModelScope.launch {
            settingsRepository.recordGauntletFailedAttempt(maxAttempts, lockoutDurationMs)
        }
    }

    fun resetGauntletFailedAttempts() {
        viewModelScope.launch {
            settingsRepository.resetGauntletFailedAttempts()
        }
    }

    private fun computeStartOfDayEpochMs(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val blocklistRepository: BlocklistRepository,
        private val rewireRepository: RewireRepository,
        private val vpnRunningFlow: StateFlow<Boolean>,
        private val accessibilityRunningFlow: StateFlow<Boolean>,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ShieldViewModel(
                settingsRepository = settingsRepository,
                blocklistRepository = blocklistRepository,
                rewireRepository = rewireRepository,
                vpnRunningFlow = vpnRunningFlow,
                accessibilityRunningFlow = accessibilityRunningFlow,
            ) as T
        }
    }
}
