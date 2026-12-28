package com.sentinel.app.core.data.rewire

import kotlin.math.ceil

/**
 * Pure policy evaluator routing app launches and web domain checks through Rewire Mode.
 *
 * Returns `null` when no active Rewire schedule matches the target, allowing existing
 * static Hard Block rules in Sentinel to run untouched.
 */
object PolicyEvaluator {

    const val PHASE_1_COUNTDOWN_SEC = 10
    const val PHASE_2_COUNTDOWN_SEC = 12
    const val PHASE_3_COUNTDOWN_SEC = 15
    const val PHASE_4_COUNTDOWN_SEC = 15

    fun evaluateApp(
        packageName: String,
        schedules: List<RewireSchedule>,
        nowEpochMs: Long,
        minuteOfDay: Int,
    ): RewireDecision? {
        val schedule = schedules.firstOrNull { it.matchesPackage(packageName) } ?: return null
        return evaluateAppSchedule(schedule, nowEpochMs, minuteOfDay)
    }

    fun evaluateAppSchedule(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        minuteOfDay: Int,
    ): RewireDecision {
        if (!schedule.enabled) {
            return RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.ALLOWED,
                phase = schedule.phase,
                reason = "Rewire Mode disabled",
            )
        }

        // Active granted session (from completing friction gate, pass, or slip) allows access.
        if (nowEpochMs < schedule.activeSessionUntilEpochMs) {
            return RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.ALLOWED,
                phase = schedule.phase,
                reason = "Active Rewire session",
            )
        }

        val inQuietHours = schedule.quietHours?.contains(minuteOfDay) == true
        val inAllowedWindow = schedule.allowedWindows.any { it.contains(minuteOfDay) }

        return when (schedule.phase) {
            RewirePhase.PHASE_1 -> evaluatePhase1App(schedule, inQuietHours)
            RewirePhase.PHASE_2 -> evaluatePhase2App(schedule, inAllowedWindow)
            RewirePhase.PHASE_3 -> evaluatePhase3App(schedule, nowEpochMs, inAllowedWindow)
            RewirePhase.PHASE_4 -> evaluatePhase4App(schedule, inAllowedWindow)
        }
    }

    fun evaluateDomain(
        domain: String,
        schedules: List<RewireSchedule>,
        nowEpochMs: Long,
        minuteOfDay: Int,
    ): RewireDecision? {
        val schedule = schedules.firstOrNull { it.matchesDomain(domain) } ?: return null
        return evaluateDomainSchedule(schedule, nowEpochMs, minuteOfDay)
    }

    fun evaluateDomainSchedule(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        minuteOfDay: Int,
    ): RewireDecision {
        if (!schedule.enabled) {
            return RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.ALLOWED,
                phase = schedule.phase,
                reason = "Rewire Mode disabled",
            )
        }

        if (nowEpochMs < schedule.activeSessionUntilEpochMs) {
            return RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.ALLOWED,
                phase = schedule.phase,
                reason = "Active Rewire session",
            )
        }

        val inQuietHours = schedule.quietHours?.contains(minuteOfDay) == true
        val inAllowedWindow = schedule.allowedWindows.any { it.contains(minuteOfDay) }

        return when (schedule.phase) {
            RewirePhase.PHASE_1 -> {
                if (inQuietHours) {
                    RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.HARD_BLOCK,
                        phase = schedule.phase,
                        reason = "Step 1 quiet hours are active.",
                    )
                } else {
                    RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.ALLOWED,
                        phase = schedule.phase,
                        reason = "Step 1 web access is open outside quiet hours.",
                    )
                }
            }
            RewirePhase.PHASE_2 -> {
                if (inAllowedWindow) {
                    RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.WEB_ONLY_WINDOW,
                        phase = schedule.phase,
                        reason = "Step 2 scheduled web window is open.",
                        webFallbackUrl = schedule.primaryWebUrl(),
                    )
                } else {
                    RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.HARD_BLOCK,
                        phase = schedule.phase,
                        reason = "Step 2 web access is outside your scheduled hours.",
                    )
                }
            }
            RewirePhase.PHASE_3 -> {
                val cooldownRemainingSec = remainingCooldownSeconds(schedule, nowEpochMs)
                when {
                    cooldownRemainingSec > 0L -> RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.COOLDOWN,
                        phase = schedule.phase,
                        reason = "Step 3 short break is active.",
                        cooldownRemainingSeconds = cooldownRemainingSec,
                    )
                    inAllowedWindow -> RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.ALLOWED,
                        phase = schedule.phase,
                        reason = "Step 3 short window is open.",
                    )
                    else -> RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.HARD_BLOCK,
                        phase = schedule.phase,
                        reason = "Step 3 web access is outside your short window.",
                    )
                }
            }
            RewirePhase.PHASE_4 -> {
                if (inAllowedWindow) {
                    RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.ALLOWED,
                        phase = schedule.phase,
                        reason = "Step 4 open hours are active.",
                    )
                } else {
                    RewireDecision(
                        targetId = schedule.targetId,
                        state = RewireState.HARD_BLOCK,
                        phase = schedule.phase,
                        reason = "Step 4 full block is active.",
                        passesRemaining = schedule.dailyPassesRemaining,
                    )
                }
            }
        }
    }

    private fun evaluatePhase1App(
        schedule: RewireSchedule,
        inQuietHours: Boolean,
    ): RewireDecision {
        return when {
            inQuietHours -> RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.FRICTION_GATE,
                phase = RewirePhase.PHASE_1,
                reason = "Quiet hours active. Pause and set an intention before opening.",
                countdownSeconds = PHASE_1_COUNTDOWN_SEC,
                webFallbackUrl = schedule.primaryWebUrl(),
            )
            schedule.openCountToday >= schedule.dailyOpenCap -> RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.FRICTION_GATE,
                phase = RewirePhase.PHASE_1,
                reason = "Daily open cap reached (${schedule.openCountToday}/${schedule.dailyOpenCap}). Pause before continuing.",
                countdownSeconds = PHASE_1_COUNTDOWN_SEC + 5,
                webFallbackUrl = schedule.primaryWebUrl(),
            )
            else -> RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.FRICTION_GATE,
                phase = RewirePhase.PHASE_1,
                reason = "Step 1 pause (${schedule.openCountToday}/${schedule.dailyOpenCap} opens today).",
                countdownSeconds = PHASE_1_COUNTDOWN_SEC,
                webFallbackUrl = schedule.primaryWebUrl(),
            )
        }
    }

    private fun evaluatePhase2App(
        schedule: RewireSchedule,
        inAllowedWindow: Boolean,
    ): RewireDecision {
        return if (inAllowedWindow) {
            RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.WEB_ONLY_WINDOW,
                phase = RewirePhase.PHASE_2,
                reason = "Step 2: App is paused. Use the web version during these scheduled hours.",
                countdownSeconds = PHASE_2_COUNTDOWN_SEC,
                webFallbackUrl = schedule.primaryWebUrl(),
            )
        } else {
            RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.HARD_BLOCK,
                phase = RewirePhase.PHASE_2,
                reason = "Step 2: Blocked outside your scheduled hours.",
                webFallbackUrl = schedule.primaryWebUrl(),
            )
        }
    }

    private fun evaluatePhase3App(
        schedule: RewireSchedule,
        nowEpochMs: Long,
        inAllowedWindow: Boolean,
    ): RewireDecision {
        val cooldownRemainingSec = remainingCooldownSeconds(schedule, nowEpochMs)
        if (cooldownRemainingSec > 0L) {
            return RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.COOLDOWN,
                phase = RewirePhase.PHASE_3,
                reason = "Step 3 break: take a moment before opening again.",
                cooldownRemainingSeconds = cooldownRemainingSec,
                webFallbackUrl = schedule.primaryWebUrl(),
            )
        }
        return if (inAllowedWindow) {
            RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.FRICTION_GATE,
                phase = RewirePhase.PHASE_3,
                reason = "Step 3 short window (${schedule.sessionCapMinutes}m limit). Set your reason to open.",
                countdownSeconds = PHASE_3_COUNTDOWN_SEC,
                webFallbackUrl = schedule.primaryWebUrl(),
            )
        } else {
            RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.HARD_BLOCK,
                phase = RewirePhase.PHASE_3,
                reason = "Step 3: Blocked outside your short focus windows.",
            )
        }
    }

    private fun evaluatePhase4App(
        schedule: RewireSchedule,
        inAllowedWindow: Boolean,
    ): RewireDecision {
        return when {
            inAllowedWindow -> RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.FRICTION_GATE,
                phase = RewirePhase.PHASE_4,
                reason = "Step 4 open hours are active. Confirm why you are opening it.",
                countdownSeconds = PHASE_4_COUNTDOWN_SEC,
                passesRemaining = schedule.dailyPassesRemaining,
            )
            schedule.dailyPassesRemaining > 0 -> RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.FRICTION_GATE,
                phase = RewirePhase.PHASE_4,
                reason = "Step 4 block. Use a daily pass (${schedule.dailyPassesRemaining} left) or go back.",
                countdownSeconds = PHASE_4_COUNTDOWN_SEC,
                passesRemaining = schedule.dailyPassesRemaining,
            )
            else -> RewireDecision(
                targetId = schedule.targetId,
                state = RewireState.HARD_BLOCK,
                phase = RewirePhase.PHASE_4,
                reason = "Step 4 full block is active. No passes left today.",
                passesRemaining = 0,
            )
        }
    }

    fun remainingCooldownSeconds(schedule: RewireSchedule, nowEpochMs: Long): Long {
        if (schedule.lastExitEpochMs <= 0L || schedule.cooldownMinutes <= 0) return 0L
        val cooldownEndsAtMs = schedule.lastExitEpochMs + schedule.cooldownMinutes.toLong() * 60_000L
        val remainingMs = cooldownEndsAtMs - nowEpochMs
        return if (remainingMs > 0L) ceil(remainingMs / 1000.0).toLong() else 0L
    }
}
