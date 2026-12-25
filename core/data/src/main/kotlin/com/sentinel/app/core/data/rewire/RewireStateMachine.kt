package com.sentinel.app.core.data.rewire

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure, deterministic state machine for Rewire Mode phase progression,
 * non-punitive slip handling, pass consumption, and daily counter resets.
 */
object RewireStateMachine {

    const val DAY_MS: Long = 24L * 60L * 60L * 1000L
    const val HOLD_48H_MS: Long = 48L * 60L * 60L * 1000L
    const val DEFAULT_MIN_DAYS_PER_PHASE: Int = 7

    /**
     * Evaluates whether [schedule] should advance to the next phase.
     * Respects any active 48h slip hold ([RewireSchedule.holdUntilEpochMs]).
     */
    fun evaluatePhaseTransition(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        minDaysPerPhase: Int = DEFAULT_MIN_DAYS_PER_PHASE,
    ): RewireSchedule {
        if (!schedule.enabled || schedule.phase == RewirePhase.PHASE_4) return schedule
        if (nowEpochMs < schedule.holdUntilEpochMs) return schedule

        val requiredElapsedMs = max(1, minDaysPerPhase).toLong() * DAY_MS
        val elapsedMs = nowEpochMs - schedule.phaseStartedAtMs
        if (elapsedMs < requiredElapsedMs) return schedule

        val nextPhase = schedule.phase.nextOrSame()
        return when (nextPhase) {
            RewirePhase.PHASE_2 -> {
                // Apply ~30% reduction (within 25–35% band) to daily open cap.
                val reducedCap = max(1, (schedule.dailyOpenCap * 0.70).roundToInt())
                schedule.copy(
                    phase = RewirePhase.PHASE_2,
                    phaseStartedAtMs = nowEpochMs,
                    dailyOpenCap = reducedCap,
                    allowedWindows = schedule.allowedWindows.ifEmpty { RewireSchedule.DEFAULT_PHASE2_WINDOWS },
                )
            }
            RewirePhase.PHASE_3 -> {
                val reducedCap = max(1, (schedule.dailyOpenCap * 0.50).roundToInt())
                schedule.copy(
                    phase = RewirePhase.PHASE_3,
                    phaseStartedAtMs = nowEpochMs,
                    dailyOpenCap = reducedCap,
                    allowedWindows = RewireSchedule.DEFAULT_PHASE3_WINDOWS,
                    sessionCapMinutes = schedule.sessionCapMinutes.coerceIn(5, 15),
                    cooldownMinutes = max(10, schedule.cooldownMinutes),
                )
            }
            RewirePhase.PHASE_4 -> {
                schedule.copy(
                    phase = RewirePhase.PHASE_4,
                    phaseStartedAtMs = nowEpochMs,
                    dailyPassesRemaining = schedule.dailyPassesMax,
                )
            }
            RewirePhase.PHASE_1 -> schedule
        }
    }

    /**
     * Records a non-punitive slip.
     * Never resets the user back to [RewirePhase.PHASE_1].
     * Optionally holds the current phase for 48 hours to prevent premature escalation.
     */
    fun recordSlip(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        hold48Hours: Boolean,
        sessionDurationMinutes: Int = schedule.sessionCapMinutes,
    ): RewireSchedule {
        val newHoldUntil = if (hold48Hours) {
            max(schedule.holdUntilEpochMs, nowEpochMs + HOLD_48H_MS)
        } else {
            schedule.holdUntilEpochMs
        }
        val sessionEndMs = nowEpochMs + max(1, sessionDurationMinutes).toLong() * 60_000L
        return schedule.copy(
            holdUntilEpochMs = newHoldUntil,
            openCountToday = schedule.openCountToday + 1,
            activeSessionUntilEpochMs = max(schedule.activeSessionUntilEpochMs, sessionEndMs),
        )
    }

    /**
     * Grants a mindful session after completing the friction gate (without counting as a slip).
     */
    fun grantMindfulSession(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        sessionDurationMinutes: Int = schedule.sessionCapMinutes,
    ): RewireSchedule {
        val sessionEndMs = nowEpochMs + max(1, sessionDurationMinutes).toLong() * 60_000L
        return schedule.copy(
            openCountToday = schedule.openCountToday + 1,
            activeSessionUntilEpochMs = max(schedule.activeSessionUntilEpochMs, sessionEndMs),
        )
    }

    /**
     * Consumes one limited pass (primarily Phase 4) if available and grants a temporary session.
     */
    fun consumePass(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        sessionDurationMinutes: Int = schedule.sessionCapMinutes,
    ): RewireSchedule {
        if (schedule.dailyPassesRemaining <= 0) return schedule
        val sessionEndMs = nowEpochMs + max(1, sessionDurationMinutes).toLong() * 60_000L
        return schedule.copy(
            dailyPassesRemaining = schedule.dailyPassesRemaining - 1,
            openCountToday = schedule.openCountToday + 1,
            activeSessionUntilEpochMs = max(schedule.activeSessionUntilEpochMs, sessionEndMs),
        )
    }

    /**
     * Records when the user leaves the target app so post-exit cooldown can be enforced.
     */
    fun recordAppExit(
        schedule: RewireSchedule,
        nowEpochMs: Long,
    ): RewireSchedule = schedule.copy(
        lastExitEpochMs = nowEpochMs,
        activeSessionUntilEpochMs = 0L,
    )

    /**
     * Resets daily open count and daily passes when the calendar date rolls over.
     */
    fun resetDailyCountersIfNeeded(
        schedule: RewireSchedule,
        todayIsoDate: String,
    ): RewireSchedule {
        if (schedule.lastResetDate == todayIsoDate) return schedule
        return schedule.copy(
            openCountToday = 0,
            dailyPassesRemaining = schedule.dailyPassesMax,
            lastResetDate = todayIsoDate,
        )
    }
}
