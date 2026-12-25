package com.sentinel.app.core.data.repository

import android.os.SystemClock
import com.sentinel.app.core.data.datastore.SettingsDataStore
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<FocusShieldSettings>

    suspend fun setStrictLockEnabled(enabled: Boolean)
    suspend fun saveCredentials(masterPassword: String, unlockPattern: List<Int>, recoveryKey: String? = null)
    suspend fun setMotivationNote(note: String)
    suspend fun setVpnEnabled(enabled: Boolean)
    suspend fun setDisclosureAccepted(accepted: Boolean)
    suspend fun completeOnboarding(
        masterPassword: String? = null,
        unlockPattern: List<Int>? = null,
        recoveryKey: String? = null,
        includeSudokuInGauntlet: Boolean = false,
    )
    suspend fun grantTemporaryUnlockWindow(durationMs: Long = FocusShieldSettings.TEMP_UNLOCK_WINDOW_MS)
    suspend fun setGauntletLockedUntil(untilElapsedMs: Long)
    suspend fun recordGauntletFailedAttempt(maxAttempts: Int, lockoutDurationMs: Long): Long
    suspend fun resetGauntletFailedAttempts()
    suspend fun hasSeededDefaults(): Boolean
    suspend fun markDefaultsSeeded()
    suspend fun addCustomBrowser(packageName: String)
    suspend fun removeCustomBrowser(packageName: String)
    suspend fun setBlockUnsupportedBrowsers(enabled: Boolean)
    suspend fun setAdultContentBlockEnabled(enabled: Boolean)
    suspend fun setAllowPublicDnsFallback(enabled: Boolean)
    suspend fun setThemeMode(mode: ThemeMode) {}
    suspend fun startRecoveryTimer()
    suspend fun checkpointRecoveryTimer()
    suspend fun updateSchedule(schedule: FocusSchedule)
    suspend fun migrateLegacyCredentials()
}

class DataStoreSettingsRepository(
    private val dataStore: SettingsDataStore,
) : SettingsRepository {
    override val settings: Flow<FocusShieldSettings> = dataStore.settings

    override suspend fun setStrictLockEnabled(enabled: Boolean) {
        dataStore.setStrictLockEnabled(enabled)
    }

    override suspend fun saveCredentials(masterPassword: String, unlockPattern: List<Int>, recoveryKey: String?) {
        dataStore.saveCredentials(masterPassword, unlockPattern, recoveryKey)
    }

    override suspend fun setMotivationNote(note: String) {
        dataStore.setMotivationNote(note)
    }

    override suspend fun setVpnEnabled(enabled: Boolean) {
        dataStore.setVpnEnabled(enabled)
    }

    override suspend fun setDisclosureAccepted(accepted: Boolean) {
        dataStore.setDisclosureAccepted(accepted)
    }

    override suspend fun completeOnboarding(
        masterPassword: String?,
        unlockPattern: List<Int>?,
        recoveryKey: String?,
        includeSudokuInGauntlet: Boolean,
    ) {
        dataStore.completeOnboarding(masterPassword, unlockPattern, recoveryKey, includeSudokuInGauntlet)
    }

    override suspend fun grantTemporaryUnlockWindow(durationMs: Long) {
        dataStore.grantTemporaryUnlockWindow(SystemClock.elapsedRealtime() + durationMs)
    }

    override suspend fun setGauntletLockedUntil(untilElapsedMs: Long) {
        dataStore.setGauntletLockedUntil(untilElapsedMs)
    }

    override suspend fun recordGauntletFailedAttempt(maxAttempts: Int, lockoutDurationMs: Long): Long =
        dataStore.recordGauntletFailedAttempt(
            maxAttempts = maxAttempts,
            lockoutDurationMs = lockoutDurationMs,
            nowElapsedMs = SystemClock.elapsedRealtime(),
        )

    override suspend fun resetGauntletFailedAttempts() {
        dataStore.resetGauntletFailedAttempts()
    }

    override suspend fun hasSeededDefaults(): Boolean = dataStore.hasSeededDefaults()

    override suspend fun markDefaultsSeeded() {
        dataStore.markDefaultsSeeded()
    }

    override suspend fun addCustomBrowser(packageName: String) {
        dataStore.addCustomBrowser(packageName)
    }

    override suspend fun removeCustomBrowser(packageName: String) {
        dataStore.removeCustomBrowser(packageName)
    }

    override suspend fun setBlockUnsupportedBrowsers(enabled: Boolean) {
        dataStore.setBlockUnsupportedBrowsers(enabled)
    }

    override suspend fun setAdultContentBlockEnabled(enabled: Boolean) {
        dataStore.setAdultContentBlockEnabled(enabled)
    }

    override suspend fun setAllowPublicDnsFallback(enabled: Boolean) {
        dataStore.setAllowPublicDnsFallback(enabled)
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.setThemeMode(mode)
    }

    override suspend fun startRecoveryTimer() {
        dataStore.startRecoveryTimer(
            nowElapsedMs = SystemClock.elapsedRealtime(),
            nowEpochMs = System.currentTimeMillis(),
        )
    }

    override suspend fun checkpointRecoveryTimer() {
        dataStore.checkpointRecoveryTimer(
            nowElapsedMs = SystemClock.elapsedRealtime(),
            nowEpochMs = System.currentTimeMillis(),
        )
    }

    override suspend fun updateSchedule(schedule: FocusSchedule) {
        dataStore.updateSchedule(schedule)
    }

    override suspend fun migrateLegacyCredentials() {
        dataStore.migrateLegacyCredentials()
    }
}
