package com.sentinel.app.core.data.rewire

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Verifies there are zero conflicts between Strict Mode and Rewire Mode:
 * - Rewire Mode operates independently whether Strict Mode is ON or OFF.
 * - Active Rewire windows / friction gates / mindful sessions take precedence over
 *   static hard-block rules for the same target.
 * - Unmanaged targets still return null from PolicyEvaluator so Strict Mode / static
 *   hard-blocking runs untouched.
 */
class StrictVsRewireConflictTest {

    private val t0 = 1_700_000_000_000L

    private fun instagramRewire(
        phase: RewirePhase,
        activeSessionUntilEpochMs: Long = 0L,
        allowedWindows: List<TimeWindow> = listOf(TimeWindow(12 * 60, 13 * 60)),
        lastExitEpochMs: Long = 0L,
    ) = RewireSchedule(
        targetId = "app:com.instagram.android",
        displayName = "Instagram",
        packageName = "com.instagram.android",
        domains = listOf("instagram.com"),
        phase = phase,
        phaseStartedAtMs = t0,
        allowedWindows = allowedWindows,
        activeSessionUntilEpochMs = activeSessionUntilEpochMs,
        lastExitEpochMs = lastExitEpochMs,
    )

    @Test
    fun `Rewire Mode Phase 2 web window allows DNS even when static domain rule would sinkhole`() {
        val schedules = listOf(instagramRewire(phase = RewirePhase.PHASE_2))
        val decision = PolicyEvaluator.evaluateDomain(
            domain = "www.instagram.com",
            schedules = schedules,
            nowEpochMs = t0,
            minuteOfDay = 12 * 60 + 15,
        )
        assertNotNull(decision)
        assertEquals(RewireState.WEB_ONLY_WINDOW, decision!!.state)
        // FocusVpnService skips sinkhole for ALLOWED and WEB_ONLY_WINDOW
        val shouldSinkhole = decision.state != RewireState.ALLOWED &&
            decision.state != RewireState.WEB_ONLY_WINDOW
        assertFalse(shouldSinkhole)
    }

    @Test
    fun `Rewire Mode Phase 2 outside web window still hard-blocks DNS`() {
        val schedules = listOf(instagramRewire(phase = RewirePhase.PHASE_2))
        val decision = PolicyEvaluator.evaluateDomain(
            domain = "instagram.com",
            schedules = schedules,
            nowEpochMs = t0,
            minuteOfDay = 15 * 60,
        )
        assertNotNull(decision)
        assertEquals(RewireState.HARD_BLOCK, decision!!.state)
        val shouldSinkhole = decision.state != RewireState.ALLOWED &&
            decision.state != RewireState.WEB_ONLY_WINDOW
        assertTrue(shouldSinkhole)
    }

    @Test
    fun `Active Rewire mindful session allows app even if Strict Mode is ON`() {
        val schedules = listOf(
            instagramRewire(
                phase = RewirePhase.PHASE_1,
                activeSessionUntilEpochMs = t0 + 10 * 60_000L,
            ),
        )
        val decision = PolicyEvaluator.evaluateApp(
            packageName = "com.instagram.android",
            schedules = schedules,
            nowEpochMs = t0 + 2 * 60_000L,
            minuteOfDay = 14 * 60,
        )
        assertNotNull(decision)
        assertEquals(RewireState.ALLOWED, decision!!.state)
    }

    @Test
    fun `Unmanaged static blocked app returns null so Strict Mode hard-block runs untouched`() {
        val schedules = listOf(instagramRewire(phase = RewirePhase.PHASE_1))
        assertNull(
            PolicyEvaluator.evaluateApp(
                packageName = "com.zhiliaoapp.musically",
                schedules = schedules,
                nowEpochMs = t0,
                minuteOfDay = 12 * 60 + 15,
            ),
        )
        assertNull(
            PolicyEvaluator.evaluateDomain(
                domain = "tiktok.com",
                schedules = schedules,
                nowEpochMs = t0,
                minuteOfDay = 12 * 60 + 15,
            ),
        )
    }

    @Test
    fun `Phase 3 exit triggers cooldown without colliding with Phase 1 reset`() {
        val initial = instagramRewire(
            phase = RewirePhase.PHASE_3,
            activeSessionUntilEpochMs = t0 + 10 * 60_000L,
        )
        val exited = RewireStateMachine.recordAppExit(initial, nowEpochMs = t0 + 3 * 60_000L)
        assertEquals(0L, exited.activeSessionUntilEpochMs)
        assertEquals(RewirePhase.PHASE_3, exited.phase)

        val decision = PolicyEvaluator.evaluateAppSchedule(
            schedule = exited,
            nowEpochMs = t0 + 4 * 60_000L,
            minuteOfDay = 12 * 60 + 15,
        )
        assertEquals(RewireState.COOLDOWN, decision.state)
        assertTrue(decision.cooldownRemainingSeconds > 0L)
    }
}
