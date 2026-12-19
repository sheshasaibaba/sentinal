package com.androidblocker.serious.core.data.security

import java.security.SecureRandom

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
        input.trim().uppercase().replace("-", "").replace(" ", "")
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
)

/**
 * Pure, unit-testable engine for the 24-hour recovery timer:
 * - Same boot: advances strictly via `SystemClock.elapsedRealtime()` so changing the wall clock
 *   forward or backward has ZERO effect.
 * - Across a reboot (`nowElapsedMs < lastAnchorElapsedMs`): preserves all previously accumulated
 *   progress and credits elapsed boot + bounded power-off wall time (capped at 12h per reboot so
 *   a single clock-jump + reboot cannot bypass the 24h wait, while normal restarts never lose time).
 */
object RecoveryTimerEngine {
    const val RECOVERY_DURATION_MS: Long = 24L * 60L * 60L * 1000L
    const val MAX_REBOOT_GAP_CREDIT_MS: Long = 12L * 60L * 60L * 1000L

    fun start(nowElapsedMs: Long, nowEpochMs: Long): RecoveryTimerState = RecoveryTimerState(
        isActive = true,
        accumulatedMs = 0L,
        lastAnchorElapsedMs = nowElapsedMs,
        lastAnchorEpochMs = nowEpochMs,
    )

    fun advance(
        state: RecoveryTimerState,
        nowElapsedMs: Long,
        nowEpochMs: Long,
    ): RecoveryTimerState {
        if (!state.isActive) return state
        val delta = if (nowElapsedMs >= state.lastAnchorElapsedMs) {
            // Same boot: pure monotonic elapsed time (100% immune to wall-clock edits)
            nowElapsedMs - state.lastAnchorElapsedMs
        } else {
            // Device rebooted: elapsedRealtime restarted from 0. Keep all prior accumulatedMs and
            // credit bounded wall-clock power-off time or uptime since boot, whichever is larger.
            val wallDelta = (nowEpochMs - state.lastAnchorEpochMs).coerceAtLeast(0L)
            maxOf(nowElapsedMs, wallDelta.coerceAtMost(MAX_REBOOT_GAP_CREDIT_MS))
        }
        val nextAccumulated = (state.accumulatedMs + delta).coerceIn(0L, RECOVERY_DURATION_MS)
        return state.copy(
            accumulatedMs = nextAccumulated,
            lastAnchorElapsedMs = nowElapsedMs,
            lastAnchorEpochMs = nowEpochMs,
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
        return "%02dh %02dm %02ds".format(hours, minutes, seconds)
    }
}
