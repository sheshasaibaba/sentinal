package com.sentinel.app.core.data.model

import android.os.SystemClock
import com.sentinel.app.core.data.schedule.FocusScheduleEvaluator
import com.sentinel.app.core.data.security.RecoveryKeyGenerator
import com.sentinel.app.core.data.security.RecoveryTimerEngine
import com.sentinel.app.core.data.security.RecoveryTimerState
import com.sentinel.app.core.data.security.SecretHasher
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM,
}

enum class BlockedTargetType {
    UNINSTALLED_APP,
    WEBSITE,
}

enum class BlockSource {
    DNS_VPN,
    APP_TIMER,
    ACCESSIBILITY_PLAY_STORE,
    ACCESSIBILITY_SETTINGS_TAMPER,
    ACCESSIBILITY_BROWSER,
}

data class AppLimit(
    val packageName: String,
    val appName: String,
    val dailyLimitMinutes: Int,
    val usedMinutesToday: Int,
    val lastResetDate: String,
    val isBlocked: Boolean,
) {
    val remainingMinutes: Int
        get() = (dailyLimitMinutes - usedMinutesToday).coerceAtLeast(0)

    val remainingProgress: Float
        get() = if (dailyLimitMinutes <= 0) {
            0f
        } else {
            (remainingMinutes.toFloat() / dailyLimitMinutes.toFloat()).coerceIn(0f, 1f)
        }
}

data class BlockedTarget(
    val id: Long = 0,
    val value: String,
    val type: BlockedTargetType,
    val createdAt: Long = System.currentTimeMillis(),
)

data class BlockLogEntry(
    val id: Long = 0,
    val target: String,
    val source: BlockSource,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)

data class ResistedTargetStat(
    val target: String,
    val count: Int,
)

data class FocusSchedule(
    val id: String,
    val name: String,
    val startHour: Int,
    val startMinute: Int = 0,
    val endHour: Int,
    val endMinute: Int = 0,
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7), // ISO 1=Mon..7=Sun
    val enabled: Boolean = false,
) {
    companion object {
        val DEFAULTS: List<FocusSchedule> = listOf(
            FocusSchedule(
                id = "deep_work",
                name = "Deep Work",
                startHour = 9,
                startMinute = 0,
                endHour = 17,
                endMinute = 0,
                daysOfWeek = setOf(1, 2, 3, 4, 5),
                enabled = false,
            ),
            FocusSchedule(
                id = "bedtime",
                name = "Bedtime Wind-Down",
                startHour = 22,
                startMinute = 0,
                endHour = 7,
                endMinute = 0,
                daysOfWeek = setOf(1, 2, 3, 4, 5, 6, 7),
                enabled = false,
            ),
            FocusSchedule(
                id = "weekend",
                name = "Weekend Guard",
                startHour = 8,
                startMinute = 0,
                endHour = 23,
                endMinute = 0,
                daysOfWeek = setOf(6, 7),
                enabled = false,
            ),
        )
    }
}

data class FocusShieldSettings(
    val isStrictLockEnabled: Boolean = false,
    /** Salted PBKDF2 hash (or legacy plain-text) of the master password. Never the raw secret. */
    val passwordHash: String = "",
    /** Salted PBKDF2 hash (or legacy plain-text) of the unlock pattern. */
    val patternHash: String = "",
    val motivationNote: String = DEFAULT_MOTIVATION_NOTE,
    val isVpnEnabled: Boolean = false,
    val disclosureAccepted: Boolean = false,
    val onboardingCompleted: Boolean = false,
    /** Deadline on the [android.os.SystemClock.elapsedRealtime] timeline (immune to wall-clock edits). */
    val temporaryUnlockUntilElapsedMs: Long = 0L,
    /** Scheduled focus profiles that auto-engage Strict Lock during their active windows. */
    val schedules: List<FocusSchedule> = FocusSchedule.DEFAULTS,
    /** ISO local date (YYYY-MM-DD) when the user's current continuous protection streak began. */
    val streakStartDateIso: String = "",
    /** Salted PBKDF2 hash of the 16-character offline Recovery Passcode. */
    val recoveryKeyHash: String = "",
    /** Reboot-safe 24-hour credential recovery countdown state. */
    val recoveryTimer: RecoveryTimerState = RecoveryTimerState(),
    /** Monotonic deadline for Gauntlet brute-force lockout (immune to close/reopen & wall-clock edits). */
    val gauntletLockedUntilElapsedMs: Long = 0L,
    /** Persisted count of consecutive failed Gauntlet credential attempts (survives cancel/rotation). */
    val gauntletFailedAttempts: Int = 0,
    /** User-added browser or in-app-browser packages monitored for blocked websites without VPN. */
    val customBrowserPackages: Set<String> = emptySet(),
    /** When true, any detected browser not in the supported/custom list is blocked outright to prevent bypass. */
    val blockUnsupportedBrowsers: Boolean = false,
    /** Whether Mini Sudoku is included in the Unlock Gauntlet game pool (chosen during onboarding). */
    val includeSudokuInGauntlet: Boolean = false,
    /** Blocks built-in adult content domains (930k+ sites) when opted in by the user. */
    val isAdultContentBlockEnabled: Boolean = false,
    /**
     * True when DataStore detected file corruption or an unreadable storage error and entered
     * fail-safe recovery mode instead of silently resetting security settings.
     */
    val storageRecoveryRequired: Boolean = false,
    /**
     * Opt-in flag allowing the local DNS VPN to fall back to public resolvers (Cloudflare / Google)
     * when the active network's configured DNS servers fail or are unavailable. Disabled by default
     * so DNS queries are never silently sent to third-party resolvers.
     */
    val allowPublicDnsFallback: Boolean = false,
    /** User-chosen appearance: DARK, LIGHT, or SYSTEM. */
    val themeMode: ThemeMode = ThemeMode.DARK,
) {
    val hasCredentialsConfigured: Boolean
        get() = passwordHash.isNotEmpty() && patternHash.isNotEmpty()

    val hasRecoveryKeyConfigured: Boolean
        get() = recoveryKeyHash.isNotEmpty()

    fun verifyPassword(candidate: String): Boolean =
        SecretHasher.verify(candidate, passwordHash)

    fun verifyPattern(candidate: List<Int>): Boolean {
        if (SecretHasher.verify(SecretHasher.patternToSecret(candidate), patternHash)) return true
        // Legacy comma-delimited plain-text fallback only when stored value is not yet hashed.
        return !SecretHasher.isHashed(patternHash) &&
            SecretHasher.verify(candidate.joinToString(","), patternHash)
    }

    fun verifyRecoveryKey(candidate: String): Boolean {
        if (recoveryKeyHash.isEmpty()) return false
        val normalized = RecoveryKeyGenerator.normalize(candidate)
        if (normalized.length < 16) return false
        return SecretHasher.verify(normalized, recoveryKeyHash)
    }

    fun isRecoveryReady(
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean = RecoveryTimerEngine.isReadyToReset(recoveryTimer, nowElapsedMs, nowEpochMs)

    fun activeSchedule(now: LocalDateTime = LocalDateTime.now()): FocusSchedule? =
        FocusScheduleEvaluator.activeSchedule(schedules, now)

    fun isScheduleLockActive(now: LocalDateTime = LocalDateTime.now()): Boolean =
        activeSchedule(now) != null

    /** True when manual Strict Lock OR any enabled Focus Schedule window is active right now. */
    fun isEffectiveStrictLockActive(now: LocalDateTime = LocalDateTime.now()): Boolean =
        isStrictLockEnabled || isScheduleLockActive(now)

    /**
     * The window is valid only while the monotonic clock is before the deadline AND the deadline
     * is no further away than one window length. The second condition invalidates deadlines that
     * were recorded before a reboot (elapsedRealtime restarts from zero).
     */
    fun isInTemporaryUnlockWindow(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val remaining = temporaryUnlockUntilElapsedMs - nowElapsedMs
        return remaining > 0 && remaining <= TEMP_UNLOCK_WINDOW_MS
    }

    fun effectiveGauntletLockoutUntil(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val remaining = gauntletLockedUntilElapsedMs - nowElapsedMs
        return if (remaining > 0 && remaining <= GAUNTLET_LOCKOUT_MAX_MS) gauntletLockedUntilElapsedMs else 0L
    }

    fun isStrictAntiTamperEnforced(
        nowElapsedMs: Long = SystemClock.elapsedRealtime(),
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean {
        return isEffectiveStrictLockActive(now) && !isInTemporaryUnlockWindow(nowElapsedMs)
    }

    /** Consecutive days of unbroken protection (0 if neither Strict Lock nor any schedule is enabled). */
    fun focusStreakDays(today: LocalDate = LocalDate.now()): Int {
        val anyProtectionOn = isStrictLockEnabled || schedules.any { it.enabled }
        if (!anyProtectionOn || streakStartDateIso.isBlank()) return 0
        val start = runCatching { LocalDate.parse(streakStartDateIso) }.getOrNull() ?: return 1
        val days = ChronoUnit.DAYS.between(start, today).toInt()
        return (days + 1).coerceAtLeast(1)
    }

    companion object {
        const val TEMP_UNLOCK_WINDOW_MS = 5 * 60 * 1000L // 5 minutes
        const val GAUNTLET_LOCKOUT_MAX_MS = 60 * 1000L
        const val DEFAULT_MOTIVATION_NOTE =
            "We must all suffer one of two things: the pain of discipline or the pain of regret. — Jim Rohn"
    }
}
