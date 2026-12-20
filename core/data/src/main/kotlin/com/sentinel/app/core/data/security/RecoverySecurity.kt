package com.sentinel.app.core.data.security

import java.security.SecureRandom
import java.util.Locale

/**
 * Generates and normalizes 16-character offline Recovery Passcodes (`XXXX-XXXX-XXXX-XXXX`).
 * Only the salted PBKDF2 hash of the normalized key is persisted in DataStore.
 */
object RecoveryKeyGenerator {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun generate(random: SecureRandom = secureRandom): String {
        val raw = CharArray(16) { ALPHABET[random.nextInt(ALPHABET.length)] }
        return buildString(19) {
            for (i in 0 until 16) {
                if (i > 0 && i % 4 == 0) append('-')
                append(raw[i])
            }
        }
    }

    fun normalize(input: String): String =
        input.trim().uppercase(Locale.ROOT).replace("-", "").replace(" ", "")
}

/**
 * Persisted state of a 24-hour time-locked credential recovery request.
 * Survives reboots, app restarts, and offline/airplane mode without ever losing progress.
 */
data class RecoveryTimerState(
    val isActive: Boolean = false,
    val accumulatedMs: Long = 0L,
    val lastAnchorElapsedMs: Long = 0L,
    val lastAnchorEpochMs: Long = 0L,
    /** Cumulative wall-clock credit already granted across reboots in this recovery session. */
    val rebootWallCreditUsedMs: Long = 0L,
)

/**
 * Pure, unit-testable engine for the 24-hour recovery timer:
 * - Same boot: advances strictly via `SystemClock.elapsedRealtime()` so changing the wall clock
 *   forward or backward has ZERO effect.
 * - Across a reboot (`nowElapsedMs < lastAnchorElapsedMs`): preserves all previously accumulated
 *   progress and credits either monotonic uptime since boot (`nowElapsedMs`) or bounded wall-clock
 *   power-off time. Wall-clock credit is capped **cumulatively** across the entire recovery session
 *   ([MAX_TOTAL_REBOOT_WALL_CREDIT_MS]) so repeated clock-jump + reboot cycles cannot bypass the 24h wait.
 */
object RecoveryTimerEngine {
    const val RECOVERY_DURATION_MS: Long = 24L * 60L * 60L * 1000L
    const val MAX_TOTAL_REBOOT_WALL_CREDIT_MS: Long = 4L * 60L * 60L * 1000L

    fun start(nowElapsedMs: Long, nowEpochMs: Long): RecoveryTimerState = RecoveryTimerState(
        isActive = true,
        accumulatedMs = 0L,
        lastAnchorElapsedMs = nowElapsedMs,
        lastAnchorEpochMs = nowEpochMs,
        rebootWallCreditUsedMs = 0L,
    )

    fun advance(
        state: RecoveryTimerState,
        nowElapsedMs: Long,
        nowEpochMs: Long,
    ): RecoveryTimerState {
        if (!state.isActive) return state
        val safeNowElapsed = nowElapsedMs.coerceAtLeast(0L)
        var nextRebootWallUsed = state.rebootWallCreditUsedMs.coerceIn(0L, MAX_TOTAL_REBOOT_WALL_CREDIT_MS)
        val delta = if (safeNowElapsed >= state.lastAnchorElapsedMs) {
            // Same boot: pure monotonic elapsed time (100% immune to wall-clock edits)
            safeNowElapsed - state.lastAnchorElapsedMs
        } else {
            // Device rebooted: elapsedRealtime restarted from 0. Keep all prior accumulatedMs.
            // Credit monotonic uptime since boot, or bounded cumulative wall-clock power-off time.
            val wallDelta = (nowEpochMs - state.lastAnchorEpochMs).coerceAtLeast(0L)
            val remainingWallBudget = (MAX_TOTAL_REBOOT_WALL_CREDIT_MS - nextRebootWallUsed).coerceAtLeast(0L)
            val boundedWallCredit = wallDelta.coerceAtMost(remainingWallBudget)
            if (safeNowElapsed >= boundedWallCredit) {
                // Pure monotonic uptime since boot — consumes zero wall-clock budget.
                safeNowElapsed
            } else {
                nextRebootWallUsed += boundedWallCredit
                boundedWallCredit
            }
        }
        val nextAccumulated = (state.accumulatedMs + delta).coerceIn(0L, RECOVERY_DURATION_MS)
        return state.copy(
            accumulatedMs = nextAccumulated,
            lastAnchorElapsedMs = safeNowElapsed,
            lastAnchorEpochMs = nowEpochMs,
            rebootWallCreditUsedMs = nextRebootWallUsed,
        )
    }

    fun remainingMs(
        state: RecoveryTimerState,
        nowElapsedMs: Long,
        nowEpochMs: Long,
    ): Long {
        if (!state.isActive) return RECOVERY_DURATION_MS
        val updated = advance(state, nowElapsedMs, nowEpochMs)
        return (RECOVERY_DURATION_MS - updated.accumulatedMs).coerceAtLeast(0L)
    }

    fun isReadyToReset(
        state: RecoveryTimerState,
        nowElapsedMs: Long,
        nowEpochMs: Long,
    ): Boolean = state.isActive && remainingMs(state, nowElapsedMs, nowEpochMs) == 0L

    fun progressFraction(
        state: RecoveryTimerState,
        nowElapsedMs: Long,
        nowEpochMs: Long,
    ): Float {
        if (!state.isActive) return 0f
        val updated = advance(state, nowElapsedMs, nowEpochMs)
        return (updated.accumulatedMs.toFloat() / RECOVERY_DURATION_MS.toFloat()).coerceIn(0f, 1f)
    }

    fun formatRemaining(remainingMs: Long): String {
        val totalSec = (remainingMs.coerceAtLeast(0L) + 999L) / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return "%02dh %02dm %02ds".format(Locale.US, hours, minutes, seconds)
    }
}
