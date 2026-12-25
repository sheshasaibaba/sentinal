package com.sentinel.app.core.data.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sentinel.app.core.data.model.FocusSchedule
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.model.ThemeMode
import com.sentinel.app.core.data.security.RecoveryKeyGenerator
import com.sentinel.app.core.data.security.RecoveryTimerEngine
import com.sentinel.app.core.data.security.RecoveryTimerState
import com.sentinel.app.core.data.security.SecretHasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicReference

private val Context.focusShieldDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "focus_shield_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { SettingsDataStore.createRecoveryPreferences() },
)

class SettingsDataStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val recoveryTimerBackup: RecoveryTimerBackupStore = NoOpRecoveryTimerBackupStore,
) {
    constructor(context: Context) : this(
        dataStore = context.applicationContext.focusShieldDataStore,
        recoveryTimerBackup = SharedPreferencesRecoveryTimerBackupStore(context.applicationContext),
    )

    private val lastKnownGoodPrefs = AtomicReference<Preferences?>(null)

    private object Keys {
        val IS_STRICT_LOCK_ENABLED = booleanPreferencesKey("is_strict_lock_enabled")
        val MASTER_PASSWORD = stringPreferencesKey("master_password")
        val UNLOCK_PATTERN = stringPreferencesKey("unlock_pattern")
        val MOTIVATION_NOTE = stringPreferencesKey("motivation_note")
        val IS_VPN_ENABLED = booleanPreferencesKey("is_vpn_enabled")
        val DISCLOSURE_ACCEPTED = booleanPreferencesKey("disclosure_accepted")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        // Note: key name retained for backwards compatibility; stores monotonic elapsedRealtime ms.
        val TEMP_UNLOCK_UNTIL = longPreferencesKey("temp_unlock_until_epoch_ms")
        val SCHEDULES_SERIALIZED = stringPreferencesKey("focus_schedules_v1")
        val STREAK_START_DATE = stringPreferencesKey("streak_start_date_iso")
        val RECOVERY_KEY_HASH = stringPreferencesKey("recovery_key_hash")
        val RECOVERY_TIMER_ACTIVE = booleanPreferencesKey("recovery_timer_active")
        val RECOVERY_ACCUMULATED_MS = longPreferencesKey("recovery_accumulated_ms")
        val RECOVERY_ANCHOR_ELAPSED_MS = longPreferencesKey("recovery_anchor_elapsed_ms")
        val RECOVERY_ANCHOR_EPOCH_MS = longPreferencesKey("recovery_anchor_epoch_ms")
        val RECOVERY_REBOOT_WALL_CREDIT_MS = longPreferencesKey("recovery_reboot_wall_credit_ms")
        val GAUNTLET_LOCKED_UNTIL_ELAPSED_MS = longPreferencesKey("gauntlet_locked_until_elapsed_ms")
        val GAUNTLET_FAILED_ATTEMPTS = intPreferencesKey("gauntlet_failed_attempts")
        val CUSTOM_BROWSER_PACKAGES = stringSetPreferencesKey("custom_browser_packages")
        val BLOCK_UNSUPPORTED_BROWSERS = booleanPreferencesKey("block_unsupported_browsers")
        val INCLUDE_SUDOKU_IN_GAUNTLET = booleanPreferencesKey("include_sudoku_in_gauntlet")
        val IS_ADULT_CONTENT_BLOCK_ENABLED = booleanPreferencesKey("is_adult_content_block_enabled")
        val DEFAULTS_SEEDED = booleanPreferencesKey("defaults_seeded")
        val STORAGE_RECOVERY_MODE = booleanPreferencesKey("storage_recovery_mode")
        val ALLOW_PUBLIC_DNS_FALLBACK = booleanPreferencesKey("allow_public_dns_fallback")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val settings: Flow<FocusShieldSettings> = dataStore.data
        .map { prefs ->
            lastKnownGoodPrefs.set(prefs)
            mapPreferencesToSettings(prefs, forceRecoveryFlag = false)
        }
        .catch { e ->
            if (e is IOException) {
                val fallbackPrefs = lastKnownGoodPrefs.get() ?: createRecoveryPreferences()
                emit(mapPreferencesToSettings(fallbackPrefs, forceRecoveryFlag = true))
            } else {
                throw e
            }
        }

    private fun mapPreferencesToSettings(
        prefs: Preferences,
        forceRecoveryFlag: Boolean,
    ): FocusShieldSettings {
        val schedules = decodeSchedules(prefs[Keys.SCHEDULES_SERIALIZED])
        val isRecovery = forceRecoveryFlag || (prefs[Keys.STORAGE_RECOVERY_MODE] == true)
        val primaryTimer = RecoveryTimerState(
            isActive = prefs[Keys.RECOVERY_TIMER_ACTIVE] ?: false,
            accumulatedMs = prefs[Keys.RECOVERY_ACCUMULATED_MS] ?: 0L,
            lastAnchorElapsedMs = prefs[Keys.RECOVERY_ANCHOR_ELAPSED_MS] ?: 0L,
            lastAnchorEpochMs = prefs[Keys.RECOVERY_ANCHOR_EPOCH_MS] ?: 0L,
            rebootWallCreditUsedMs = prefs[Keys.RECOVERY_REBOOT_WALL_CREDIT_MS] ?: 0L,
        )
        val effectiveTimer = mergeRecoveryTimer(primaryTimer, recoveryTimerBackup.load())
        return FocusShieldSettings(
            isStrictLockEnabled = (prefs[Keys.IS_STRICT_LOCK_ENABLED] ?: false) || isRecovery,
            passwordHash = prefs[Keys.MASTER_PASSWORD].orEmpty(),
            patternHash = prefs[Keys.UNLOCK_PATTERN].orEmpty(),
            motivationNote = prefs[Keys.MOTIVATION_NOTE]
                ?: FocusShieldSettings.DEFAULT_MOTIVATION_NOTE,
            isVpnEnabled = prefs[Keys.IS_VPN_ENABLED] ?: false,
            disclosureAccepted = prefs[Keys.DISCLOSURE_ACCEPTED] ?: isRecovery,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: isRecovery,
            temporaryUnlockUntilElapsedMs = prefs[Keys.TEMP_UNLOCK_UNTIL] ?: 0L,
            schedules = schedules,
            streakStartDateIso = prefs[Keys.STREAK_START_DATE].orEmpty(),
            recoveryKeyHash = prefs[Keys.RECOVERY_KEY_HASH].orEmpty(),
            recoveryTimer = effectiveTimer,
            gauntletLockedUntilElapsedMs = prefs[Keys.GAUNTLET_LOCKED_UNTIL_ELAPSED_MS] ?: 0L,
            gauntletFailedAttempts = (prefs[Keys.GAUNTLET_FAILED_ATTEMPTS] ?: 0).coerceAtLeast(0),
            customBrowserPackages = prefs[Keys.CUSTOM_BROWSER_PACKAGES].orEmpty(),
            blockUnsupportedBrowsers = prefs[Keys.BLOCK_UNSUPPORTED_BROWSERS] ?: false,
            includeSudokuInGauntlet = prefs[Keys.INCLUDE_SUDOKU_IN_GAUNTLET] ?: false,
            isAdultContentBlockEnabled = prefs[Keys.IS_ADULT_CONTENT_BLOCK_ENABLED] ?: false,
            storageRecoveryRequired = isRecovery,
            allowPublicDnsFallback = prefs[Keys.ALLOW_PUBLIC_DNS_FALLBACK] ?: false,
            themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
                runCatching { ThemeMode.valueOf(raw) }.getOrNull()
            } ?: ThemeMode.DARK,
        )
    }

    private fun mergeRecoveryTimer(
        primary: RecoveryTimerState,
        backup: RecoveryTimerState,
    ): RecoveryTimerState = when {
        !primary.isActive && backup.isActive -> backup
        primary.isActive && backup.isActive && backup.accumulatedMs > primary.accumulatedMs -> backup
        else -> primary
    }

    /** One-time upgrade of plain-text credentials written by earlier versions. */
    suspend fun migrateLegacyCredentials() {
        dataStore.edit { prefs ->
            val pw = prefs[Keys.MASTER_PASSWORD].orEmpty()
            if (SecretHasher.needsRehash(pw)) {
                prefs[Keys.MASTER_PASSWORD] = SecretHasher.hash(pw)
            }
            val pattern = prefs[Keys.UNLOCK_PATTERN].orEmpty()
            if (SecretHasher.needsRehash(pattern)) {
                val digits = pattern.split(LEGACY_PATTERN_DELIMITER_REGEX)
                    .mapNotNull { it.trim().toIntOrNull() }
                if (digits.isNotEmpty()) {
                    prefs[Keys.UNLOCK_PATTERN] = SecretHasher.hash(SecretHasher.patternToSecret(digits))
                }
            }
            // Seed streak start date if strict lock was already enabled before streaks shipped
            if ((prefs[Keys.IS_STRICT_LOCK_ENABLED] == true) && prefs[Keys.STREAK_START_DATE].isNullOrBlank()) {
                prefs[Keys.STREAK_START_DATE] = LocalDate.now().toString()
            }
        }
    }

    suspend fun hasSeededDefaults(): Boolean {
        val prefs = dataStore.data
            .catch { e ->
                // On storage I/O failure, fail safe and assume defaults are already seeded so we
                // do not mutate the database while storage is degraded.
                if (e is IOException) emit(preferencesOf(Keys.DEFAULTS_SEEDED to true)) else throw e
            }
            .first()
        return prefs[Keys.DEFAULTS_SEEDED] == true
    }

    suspend fun markDefaultsSeeded() {
        dataStore.edit { prefs ->
            prefs[Keys.DEFAULTS_SEEDED] = true
        }
    }

    suspend fun setStrictLockEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IS_STRICT_LOCK_ENABLED] = enabled
            if (enabled) {
                if (prefs[Keys.STREAK_START_DATE].isNullOrBlank()) {
                    prefs[Keys.STREAK_START_DATE] = LocalDate.now().toString()
                }
            } else {
                val schedules = decodeSchedules(prefs[Keys.SCHEDULES_SERIALIZED])
                if (schedules.none { it.enabled }) {
                    prefs[Keys.STREAK_START_DATE] = ""
                }
            }
        }
    }

    suspend fun updateSchedule(updated: FocusSchedule) {
        dataStore.edit { prefs ->
            val current = decodeSchedules(prefs[Keys.SCHEDULES_SERIALIZED])
            val next = current.map { if (it.id == updated.id) updated else it }
            prefs[Keys.SCHEDULES_SERIALIZED] = encodeSchedules(next)
            val anyProtection = (prefs[Keys.IS_STRICT_LOCK_ENABLED] == true) || next.any { it.enabled }
            if (anyProtection) {
                if (prefs[Keys.STREAK_START_DATE].isNullOrBlank()) {
                    prefs[Keys.STREAK_START_DATE] = LocalDate.now().toString()
                }
            } else {
                prefs[Keys.STREAK_START_DATE] = ""
            }
        }
    }

    suspend fun saveCredentials(
        masterPassword: String,
        unlockPattern: List<Int>,
        recoveryKey: String? = null,
    ) {
        require(masterPassword.isNotBlank()) { "Master password cannot be blank." }
        require(unlockPattern.size >= 4) { "Unlock pattern must connect at least 4 nodes." }
        dataStore.edit { prefs ->
            prefs[Keys.MASTER_PASSWORD] = SecretHasher.hash(masterPassword)
            prefs[Keys.UNLOCK_PATTERN] = SecretHasher.hash(SecretHasher.patternToSecret(unlockPattern))
            if (!recoveryKey.isNullOrBlank()) {
                prefs[Keys.RECOVERY_KEY_HASH] = SecretHasher.hash(RecoveryKeyGenerator.normalize(recoveryKey))
            }
            // Clear any in-flight 24h recovery countdown, failed attempts, and storage recovery flag
            prefs[Keys.STORAGE_RECOVERY_MODE] = false
            prefs[Keys.RECOVERY_TIMER_ACTIVE] = false
            prefs[Keys.RECOVERY_ACCUMULATED_MS] = 0L
            prefs[Keys.RECOVERY_ANCHOR_ELAPSED_MS] = 0L
            prefs[Keys.RECOVERY_ANCHOR_EPOCH_MS] = 0L
            prefs[Keys.RECOVERY_REBOOT_WALL_CREDIT_MS] = 0L
            prefs[Keys.GAUNTLET_FAILED_ATTEMPTS] = 0
            prefs[Keys.GAUNTLET_LOCKED_UNTIL_ELAPSED_MS] = 0L
        }
        recoveryTimerBackup.clear()
    }

    suspend fun startRecoveryTimer(nowElapsedMs: Long, nowEpochMs: Long) {
        val existingBackup = recoveryTimerBackup.load()
        if (existingBackup.isActive) {
            val advanced = RecoveryTimerEngine.advance(existingBackup, nowElapsedMs, nowEpochMs)
            recoveryTimerBackup.save(advanced)
            runCatching {
                dataStore.edit { prefs ->
                    prefs[Keys.RECOVERY_TIMER_ACTIVE] = advanced.isActive
                    prefs[Keys.RECOVERY_ACCUMULATED_MS] = advanced.accumulatedMs
                    prefs[Keys.RECOVERY_ANCHOR_ELAPSED_MS] = advanced.lastAnchorElapsedMs
                    prefs[Keys.RECOVERY_ANCHOR_EPOCH_MS] = advanced.lastAnchorEpochMs
                    prefs[Keys.RECOVERY_REBOOT_WALL_CREDIT_MS] = advanced.rebootWallCreditUsedMs
                }
            }
            return
        }

        val started = RecoveryTimerEngine.start(nowElapsedMs, nowEpochMs)
        var persistedState: RecoveryTimerState = started
        val editResult = runCatching {
            dataStore.edit { prefs ->
                // Never reset an already-running recovery timer!
                if (prefs[Keys.RECOVERY_TIMER_ACTIVE] == true) {
                    persistedState = RecoveryTimerState(
                        isActive = true,
                        accumulatedMs = prefs[Keys.RECOVERY_ACCUMULATED_MS] ?: 0L,
                        lastAnchorElapsedMs = prefs[Keys.RECOVERY_ANCHOR_ELAPSED_MS] ?: nowElapsedMs,
                        lastAnchorEpochMs = prefs[Keys.RECOVERY_ANCHOR_EPOCH_MS] ?: nowEpochMs,
                        rebootWallCreditUsedMs = prefs[Keys.RECOVERY_REBOOT_WALL_CREDIT_MS] ?: 0L,
                    )
                    return@edit
                }
                prefs[Keys.RECOVERY_TIMER_ACTIVE] = started.isActive
                prefs[Keys.RECOVERY_ACCUMULATED_MS] = started.accumulatedMs
                prefs[Keys.RECOVERY_ANCHOR_ELAPSED_MS] = started.lastAnchorElapsedMs
                prefs[Keys.RECOVERY_ANCHOR_EPOCH_MS] = started.lastAnchorEpochMs
                prefs[Keys.RECOVERY_REBOOT_WALL_CREDIT_MS] = started.rebootWallCreditUsedMs
            }
        }
        // Persist to the independent backup even if primary DataStore edit threw IOException.
        recoveryTimerBackup.save(persistedState)
        if (editResult.isFailure && editResult.exceptionOrNull() !is IOException) {
            throw editResult.exceptionOrNull()!!
        }
    }

    suspend fun checkpointRecoveryTimer(nowElapsedMs: Long, nowEpochMs: Long) {
        val backupState = recoveryTimerBackup.load()
        var advancedState: RecoveryTimerState? = null
        val editResult = runCatching {
            dataStore.edit { prefs ->
                val primary = RecoveryTimerState(
                    isActive = prefs[Keys.RECOVERY_TIMER_ACTIVE] == true,
                    accumulatedMs = prefs[Keys.RECOVERY_ACCUMULATED_MS] ?: 0L,
                    lastAnchorElapsedMs = prefs[Keys.RECOVERY_ANCHOR_ELAPSED_MS] ?: 0L,
                    lastAnchorEpochMs = prefs[Keys.RECOVERY_ANCHOR_EPOCH_MS] ?: 0L,
                    rebootWallCreditUsedMs = prefs[Keys.RECOVERY_REBOOT_WALL_CREDIT_MS] ?: 0L,
                )
                val current = mergeRecoveryTimer(primary, backupState)
                if (!current.isActive) return@edit
                val advanced = RecoveryTimerEngine.advance(current, nowElapsedMs, nowEpochMs)
                advancedState = advanced
                prefs[Keys.RECOVERY_TIMER_ACTIVE] = advanced.isActive
                prefs[Keys.RECOVERY_ACCUMULATED_MS] = advanced.accumulatedMs
                prefs[Keys.RECOVERY_ANCHOR_ELAPSED_MS] = advanced.lastAnchorElapsedMs
                prefs[Keys.RECOVERY_ANCHOR_EPOCH_MS] = advanced.lastAnchorEpochMs
                prefs[Keys.RECOVERY_REBOOT_WALL_CREDIT_MS] = advanced.rebootWallCreditUsedMs
            }
        }
        val toBackup = advancedState ?: if (backupState.isActive) {
            RecoveryTimerEngine.advance(backupState, nowElapsedMs, nowEpochMs)
        } else {
            null
        }
        if (toBackup != null) {
            recoveryTimerBackup.save(toBackup)
        }
        if (editResult.isFailure && editResult.exceptionOrNull() !is IOException) {
            throw editResult.exceptionOrNull()!!
        }
    }

    suspend fun setMotivationNote(note: String) {
        dataStore.edit { prefs ->
            prefs[Keys.MOTIVATION_NOTE] = note.ifBlank {
                FocusShieldSettings.DEFAULT_MOTIVATION_NOTE
            }
        }
    }

    suspend fun setVpnEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IS_VPN_ENABLED] = enabled
        }
    }

    suspend fun setDisclosureAccepted(accepted: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.DISCLOSURE_ACCEPTED] = accepted
        }
    }

    suspend fun completeOnboarding(
        masterPassword: String? = null,
        unlockPattern: List<Int>? = null,
        recoveryKey: String? = null,
        includeSudokuInGauntlet: Boolean = false,
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.DISCLOSURE_ACCEPTED] = true
            prefs[Keys.ONBOARDING_COMPLETED] = true
            prefs[Keys.INCLUDE_SUDOKU_IN_GAUNTLET] = includeSudokuInGauntlet
            if (!masterPassword.isNullOrBlank() && unlockPattern != null && unlockPattern.size >= 4) {
                prefs[Keys.MASTER_PASSWORD] = SecretHasher.hash(masterPassword)
                prefs[Keys.UNLOCK_PATTERN] = SecretHasher.hash(SecretHasher.patternToSecret(unlockPattern))
                if (!recoveryKey.isNullOrBlank()) {
                    prefs[Keys.RECOVERY_KEY_HASH] = SecretHasher.hash(RecoveryKeyGenerator.normalize(recoveryKey))
                }
                prefs[Keys.STORAGE_RECOVERY_MODE] = false
            }
        }
    }

    suspend fun grantTemporaryUnlockWindow(untilElapsedMs: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.TEMP_UNLOCK_UNTIL] = untilElapsedMs
        }
    }

    suspend fun setGauntletLockedUntil(untilElapsedMs: Long) {
        dataStore.edit { prefs ->
            prefs[Keys.GAUNTLET_LOCKED_UNTIL_ELAPSED_MS] = untilElapsedMs
        }
    }

    /**
     * Atomically records a failed Gauntlet credential attempt. When [maxAttempts] is reached,
     * resets the counter to 0 and persists a lockout deadline on the monotonic clock, returning
     * that deadline (or 0L if lockout was not triggered yet).
     */
    suspend fun recordGauntletFailedAttempt(
        maxAttempts: Int,
        lockoutDurationMs: Long,
        nowElapsedMs: Long,
    ): Long {
        var newDeadline = 0L
        dataStore.edit { prefs ->
            val current = (prefs[Keys.GAUNTLET_FAILED_ATTEMPTS] ?: 0).coerceAtLeast(0) + 1
            if (current >= maxAttempts) {
                newDeadline = nowElapsedMs + lockoutDurationMs
                prefs[Keys.GAUNTLET_FAILED_ATTEMPTS] = 0
                prefs[Keys.GAUNTLET_LOCKED_UNTIL_ELAPSED_MS] = newDeadline
            } else {
                prefs[Keys.GAUNTLET_FAILED_ATTEMPTS] = current
            }
        }
        return newDeadline
    }

    suspend fun resetGauntletFailedAttempts() {
        dataStore.edit { prefs ->
            prefs[Keys.GAUNTLET_FAILED_ATTEMPTS] = 0
            prefs[Keys.GAUNTLET_LOCKED_UNTIL_ELAPSED_MS] = 0L
        }
    }

    suspend fun addCustomBrowser(packageName: String) {
        val cleaned = packageName.trim()
        if (cleaned.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_BROWSER_PACKAGES] = prefs[Keys.CUSTOM_BROWSER_PACKAGES].orEmpty() + cleaned
        }
    }

    suspend fun removeCustomBrowser(packageName: String) {
        dataStore.edit { prefs ->
            prefs[Keys.CUSTOM_BROWSER_PACKAGES] = prefs[Keys.CUSTOM_BROWSER_PACKAGES].orEmpty() - packageName
        }
    }

    suspend fun setBlockUnsupportedBrowsers(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.BLOCK_UNSUPPORTED_BROWSERS] = enabled
        }
    }

    suspend fun setAdultContentBlockEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.IS_ADULT_CONTENT_BLOCK_ENABLED] = enabled
        }
    }

    suspend fun setAllowPublicDnsFallback(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.ALLOW_PUBLIC_DNS_FALLBACK] = enabled
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    companion object {
        private val LEGACY_PATTERN_DELIMITER_REGEX = Regex("[,\\-\\s]+")

        /**
         * Fail-safe recovery state emitted when the DataStore file is corrupted or unreadable on
         * cold start. Preserves Strict Lock enforcement and marks [Keys.STORAGE_RECOVERY_MODE]
         * instead of silently resetting protection to off.
         */
        fun createRecoveryPreferences(): Preferences = preferencesOf(
            Keys.STORAGE_RECOVERY_MODE to true,
            Keys.IS_STRICT_LOCK_ENABLED to true,
            Keys.DISCLOSURE_ACCEPTED to true,
            Keys.ONBOARDING_COMPLETED to true,
            Keys.DEFAULTS_SEEDED to true,
        )

        internal fun encodeSchedules(schedules: List<FocusSchedule>): String =
            schedules.joinToString(";") { s ->
                val days = s.daysOfWeek.sorted().joinToString(",")
                "${s.id}|${if (s.enabled) 1 else 0}|${s.startHour}|${s.startMinute}|${s.endHour}|${s.endMinute}|$days"
            }

        internal fun decodeSchedules(raw: String?): List<FocusSchedule> {
            if (raw.isNullOrBlank()) return FocusSchedule.DEFAULTS
            val byId = HashMap<String, FocusSchedule>()
            for (token in raw.split(";")) {
                val parts = token.split("|")
                if (parts.size < 6) continue
                val id = parts[0]
                val base = FocusSchedule.DEFAULTS.firstOrNull { it.id == id } ?: continue
                val enabled = parts[1] == "1"
                val startH = parts[2].toIntOrNull()?.coerceIn(0, 23) ?: base.startHour
                val startM = parts[3].toIntOrNull()?.coerceIn(0, 59) ?: base.startMinute
                val endH = parts[4].toIntOrNull()?.coerceIn(0, 23) ?: base.endHour
                val endM = parts[5].toIntOrNull()?.coerceIn(0, 59) ?: base.endMinute
                val daysRaw = parts.getOrNull(6)
                val days = when {
                    daysRaw == null -> base.daysOfWeek
                    daysRaw.isBlank() -> emptySet()
                    else -> daysRaw.split(",")
                        .mapNotNull { it.trim().toIntOrNull() }
                        .filter { it in 1..7 }
                        .toSet()
                        .ifEmpty { base.daysOfWeek }
                }
                byId[id] = base.copy(
                    enabled = enabled && days.isNotEmpty(),
                    startHour = startH,
                    startMinute = startM,
                    endHour = endH,
                    endMinute = endM,
                    daysOfWeek = days,
                )
            }
            return FocusSchedule.DEFAULTS.map { byId[it.id] ?: it }
        }
    }
}
