package com.sentinel.app.core.data.rewire

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PolicyEvaluatorTest {

    private val t0 = 1_700_000_000_000L

    private fun schedule(
        phase: RewirePhase,
        openCountToday: Int = 0,
        dailyOpenCap: Int = 10,
        quietHours: TimeWindow? = TimeWindow(22 * 60, 7 * 60),
        allowedWindows: List<TimeWindow> = listOf(TimeWindow(12 * 60, 13 * 60)),
        cooldownMinutes: Int = 20,
        lastExitEpochMs: Long = 0L,
        activeSessionUntilEpochMs: Long = 0L,
        dailyPassesRemaining: Int = 2,
    ) = RewireSchedule(
        targetId = "app:com.instagram.android",
        displayName = "Instagram",
        packageName = "com.instagram.android",
        domains = listOf("instagram.com"),
        phase = phase,
        phaseStartedAtMs = t0,
        openCountToday = openCountToday,
        dailyOpenCap = dailyOpenCap,
        quietHours = quietHours,
        allowedWindows = allowedWindows,
        cooldownMinutes = cooldownMinutes,
        lastExitEpochMs = lastExitEpochMs,
        activeSessionUntilEpochMs = activeSessionUntilEpochMs,
        dailyPassesRemaining = dailyPassesRemaining,
    )

    @Test
    fun `returns null for unmanaged package or domain so static rules run untouched`() {
        val list = listOf(schedule(RewirePhase.PHASE_1))
        assertNull(PolicyEvaluator.evaluateApp("com.unrelated.app", list, t0, 12 * 60))
        assertNull(PolicyEvaluator.evaluateDomain("example.org", list, t0, 12 * 60))
    }

    @Test
    fun `active granted session returns ALLOWED across phases`() {
        val s = schedule(RewirePhase.PHASE_4, activeSessionUntilEpochMs = t0 + 60_000L)
        val appDecision = PolicyEvaluator.evaluateAppSchedule(s, nowEpochMs = t0 + 10_000L, minuteOfDay = 15 * 60)
        assertEquals(RewireState.ALLOWED, appDecision.state)
    }

    @Test
    fun `Phase 1 shows FRICTION_GATE with longer countdown when open cap reached`() {
        val underCap = schedule(RewirePhase.PHASE_1, openCountToday = 3, dailyOpenCap = 10)
        val underDecision = PolicyEvaluator.evaluateAppSchedule(underCap, t0, minuteOfDay = 14 * 60)
        assertEquals(RewireState.FRICTION_GATE, underDecision.state)
        assertEquals(PolicyEvaluator.PHASE_1_COUNTDOWN_SEC, underDecision.countdownSeconds)

        val atCap = schedule(RewirePhase.PHASE_1, openCountToday = 10, dailyOpenCap = 10)
        val capDecision = PolicyEvaluator.evaluateAppSchedule(atCap, t0, minuteOfDay = 14 * 60)
        assertEquals(RewireState.FRICTION_GATE, capDecision.state)
        assertTrue(capDecision.countdownSeconds > PolicyEvaluator.PHASE_1_COUNTDOWN_SEC)
    }

    @Test
    fun `Phase 2 returns WEB_ONLY_WINDOW inside window and HARD_BLOCK outside`() {
        val s = schedule(RewirePhase.PHASE_2, allowedWindows = listOf(TimeWindow(12 * 60, 13 * 60)))

        val inWindowApp = PolicyEvaluator.evaluateAppSchedule(s, t0, minuteOfDay = 12 * 60 + 15)
        assertEquals(RewireState.WEB_ONLY_WINDOW, inWindowApp.state)
        assertEquals("https://instagram.com", inWindowApp.webFallbackUrl)

        val inWindowDomain = PolicyEvaluator.evaluateDomainSchedule(s, t0, minuteOfDay = 12 * 60 + 15)
        assertEquals(RewireState.WEB_ONLY_WINDOW, inWindowDomain.state)

        val outWindowApp = PolicyEvaluator.evaluateAppSchedule(s, t0, minuteOfDay = 15 * 60)
        assertEquals(RewireState.HARD_BLOCK, outWindowApp.state)

        val outWindowDomain = PolicyEvaluator.evaluateDomainSchedule(s, t0, minuteOfDay = 15 * 60)
        assertEquals(RewireState.HARD_BLOCK, outWindowDomain.state)
    }

    @Test
    fun `Phase 3 enforces post-exit COOLDOWN before allowing short window`() {
        val exitTime = t0
        val s = schedule(
            phase = RewirePhase.PHASE_3,
            allowedWindows = listOf(TimeWindow(12 * 60, 13 * 60)),
            cooldownMinutes = 20,
            lastExitEpochMs = exitTime,
        )

        // 5 minutes after exit -> 15 minutes remaining cooldown
        val duringCooldown = PolicyEvaluator.evaluateAppSchedule(s, nowEpochMs = exitTime + 5 * 60_000L, minuteOfDay = 12 * 60 + 10)
        assertEquals(RewireState.COOLDOWN, duringCooldown.state)
        assertEquals(15 * 60L, duringCooldown.cooldownRemainingSeconds)

        // 25 minutes after exit inside window -> FRICTION_GATE
        val afterCooldown = PolicyEvaluator.evaluateAppSchedule(s, nowEpochMs = exitTime + 25 * 60_000L, minuteOfDay = 12 * 60 + 30)
        assertEquals(RewireState.FRICTION_GATE, afterCooldown.state)
    }

    @Test
    fun `Phase 4 defaults to HARD_BLOCK when no passes and outside office hours`() {
        val noPasses = schedule(
            phase = RewirePhase.PHASE_4,
            allowedWindows = emptyList(),
            dailyPassesRemaining = 0,
        )
        val blocked = PolicyEvaluator.evaluateAppSchedule(noPasses, t0, minuteOfDay = 15 * 60)
        assertEquals(RewireState.HARD_BLOCK, blocked.state)

        val withPass = noPasses.copy(dailyPassesRemaining = 1)
        val passGate = PolicyEvaluator.evaluateAppSchedule(withPass, t0, minuteOfDay = 15 * 60)
        assertEquals(RewireState.FRICTION_GATE, passGate.state)
        assertEquals(1, passGate.passesRemaining)
    }
}
