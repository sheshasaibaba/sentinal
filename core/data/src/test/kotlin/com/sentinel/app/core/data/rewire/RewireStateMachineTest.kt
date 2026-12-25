package com.sentinel.app.core.data.rewire

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RewireStateMachineTest {

    private val t0 = 1_700_000_000_000L

    private fun baseSchedule(
        phase: RewirePhase = RewirePhase.PHASE_1,
        phaseStartedAtMs: Long = t0,
        holdUntilEpochMs: Long = 0L,
        dailyOpenCap: Int = 10,
        dailyPassesMax: Int = 2,
        dailyPassesRemaining: Int = 2,
    ) = RewireSchedule(
        targetId = "app:com.example.social",
        displayName = "Social",
        packageName = "com.example.social",
        domains = listOf("social.com"),
        phase = phase,
        phaseStartedAtMs = phaseStartedAtMs,
        holdUntilEpochMs = holdUntilEpochMs,
        dailyOpenCap = dailyOpenCap,
        dailyPassesMax = dailyPassesMax,
        dailyPassesRemaining = dailyPassesRemaining,
        lastResetDate = "2026-12-20",
    )

    @Test
    fun `does not advance before 7-day boundary`() {
        val schedule = baseSchedule(phase = RewirePhase.PHASE_1)
        val after6Days = RewireStateMachine.evaluatePhaseTransition(
            schedule = schedule,
            nowEpochMs = t0 + 6 * RewireStateMachine.DAY_MS,
        )
        assertEquals(RewirePhase.PHASE_1, after6Days.phase)
    }

    @Test
    fun `advances Phase 1 to Phase 2 at 7-day boundary with 25-35 percent cap reduction`() {
        val schedule = baseSchedule(phase = RewirePhase.PHASE_1, dailyOpenCap = 10)
        val after7Days = RewireStateMachine.evaluatePhaseTransition(
            schedule = schedule,
            nowEpochMs = t0 + 7 * RewireStateMachine.DAY_MS,
        )
        assertEquals(RewirePhase.PHASE_2, after7Days.phase)
        assertEquals(7, after7Days.dailyOpenCap) // 30% reduction
        assertEquals(t0 + 7 * RewireStateMachine.DAY_MS, after7Days.phaseStartedAtMs)
    }

    @Test
    fun `advances Phase 2 to Phase 3 and Phase 3 to Phase 4 and caps at Phase 4`() {
        val p2 = baseSchedule(phase = RewirePhase.PHASE_2, dailyOpenCap = 8)
        val p3 = RewireStateMachine.evaluatePhaseTransition(p2, t0 + 7 * RewireStateMachine.DAY_MS)
        assertEquals(RewirePhase.PHASE_3, p3.phase)
        assertEquals(4, p3.dailyOpenCap)

        val p4 = RewireStateMachine.evaluatePhaseTransition(p3, p3.phaseStartedAtMs + 7 * RewireStateMachine.DAY_MS)
        assertEquals(RewirePhase.PHASE_4, p4.phase)

        val stillP4 = RewireStateMachine.evaluatePhaseTransition(p4, p4.phaseStartedAtMs + 30 * RewireStateMachine.DAY_MS)
        assertEquals(RewirePhase.PHASE_4, stillP4.phase)
    }

    @Test
    fun `non-punitive slip never resets back to Phase 1 and holds phase for 48h when requested`() {
        val p3 = baseSchedule(phase = RewirePhase.PHASE_3, phaseStartedAtMs = t0)
        val slipTime = t0 + 6 * RewireStateMachine.DAY_MS
        val afterSlip = RewireStateMachine.recordSlip(p3, nowEpochMs = slipTime, hold48Hours = true)

        assertEquals(RewirePhase.PHASE_3, afterSlip.phase)
        assertEquals(slipTime + RewireStateMachine.HOLD_48H_MS, afterSlip.holdUntilEpochMs)
        assertEquals(1, afterSlip.openCountToday)
        assertTrue(afterSlip.activeSessionUntilEpochMs > slipTime)

        // At 7 days (24h after slip), 48h hold prevents advancing to Phase 4.
        val duringHold = RewireStateMachine.evaluatePhaseTransition(
            afterSlip,
            nowEpochMs = t0 + 7 * RewireStateMachine.DAY_MS,
        )
        assertEquals(RewirePhase.PHASE_3, duringHold.phase)

        // After 48h hold expires, phase advances normally.
        val afterHold = RewireStateMachine.evaluatePhaseTransition(
            afterSlip,
            nowEpochMs = slipTime + RewireStateMachine.HOLD_48H_MS,
        )
        assertEquals(RewirePhase.PHASE_4, afterHold.phase)
    }

    @Test
    fun `consumePass decrements remaining passes and grants session`() {
        val p4 = baseSchedule(phase = RewirePhase.PHASE_4, dailyPassesRemaining = 2)
        val afterFirst = RewireStateMachine.consumePass(p4, nowEpochMs = t0, sessionDurationMinutes = 10)
        assertEquals(1, afterFirst.dailyPassesRemaining)
        assertEquals(t0 + 10 * 60_000L, afterFirst.activeSessionUntilEpochMs)

        val afterSecond = RewireStateMachine.consumePass(afterFirst, nowEpochMs = t0 + 1000L, sessionDurationMinutes = 10)
        assertEquals(0, afterSecond.dailyPassesRemaining)

        // No-op when 0 passes remain.
        val afterThird = RewireStateMachine.consumePass(afterSecond, nowEpochMs = t0 + 2000L, sessionDurationMinutes = 10)
        assertEquals(0, afterThird.dailyPassesRemaining)
    }

    @Test
    fun `resetDailyCountersIfNeeded resets opens and passes on new calendar day`() {
        val used = baseSchedule(phase = RewirePhase.PHASE_4, dailyPassesMax = 2, dailyPassesRemaining = 0)
            .copy(openCountToday = 9, lastResetDate = "2026-12-20")

        val sameDay = RewireStateMachine.resetDailyCountersIfNeeded(used, "2026-12-20")
        assertEquals(9, sameDay.openCountToday)
        assertEquals(0, sameDay.dailyPassesRemaining)

        val nextDay = RewireStateMachine.resetDailyCountersIfNeeded(used, "2026-12-21")
        assertEquals(0, nextDay.openCountToday)
        assertEquals(2, nextDay.dailyPassesRemaining)
        assertEquals("2026-12-21", nextDay.lastResetDate)
    }
}
