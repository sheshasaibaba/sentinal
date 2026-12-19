package com.androidblocker.serious.core.blocker

import com.androidblocker.serious.core.blocker.usage.DailyUsageTracker
import com.androidblocker.serious.core.blocker.usage.UsageEventRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DailyUsageTrackerTest {

    @Test
    fun `closes active foreground session on SCREEN_NON_INTERACTIVE so screen-off time is not counted`() {
        val t0 = 1_000_000L
        val events = listOf(
            UsageEventRecord("com.instagram.android", DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, t0),
            // User locks screen after 5 minutes
            UsageEventRecord("android", DailyUsageTracker.EVENT_SCREEN_NON_INTERACTIVE, t0 + 300_000L),
        )

        // Query 2 hours later while screen is still off -> must be 5 minutes, not 120 minutes
        val totals = DailyUsageTracker.aggregateUsageMs(events, nowEpochMs = t0 + 7_200_000L)
        assertEquals(300_000L, totals["com.instagram.android"])
    }

    @Test
    fun `closes active foreground session on KEYGUARD_SHOWN`() {
        val t0 = 2_000_000L
        val events = listOf(
            UsageEventRecord("com.zhiliaoapp.musically", DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, t0),
            UsageEventRecord(null, DailyUsageTracker.EVENT_KEYGUARD_SHOWN, t0 + 120_000L),
        )

        val totals = DailyUsageTracker.aggregateUsageMs(events, nowEpochMs = t0 + 1_800_000L)
        assertEquals(120_000L, totals["com.zhiliaoapp.musically"])
    }

    @Test
    fun `aggregates multiple sessions and attributes currently active foreground session up to now`() {
        val t0 = 3_000_000L
        val events = listOf(
            // Session 1: 4 minutes
            UsageEventRecord("com.reddit.frontpage", DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, t0),
            UsageEventRecord("com.reddit.frontpage", DailyUsageTracker.EVENT_MOVE_TO_BACKGROUND, t0 + 240_000L),
            // Session 2: 3 minutes ended by ACTIVITY_STOPPED
            UsageEventRecord("com.reddit.frontpage", DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, t0 + 600_000L),
            UsageEventRecord("com.reddit.frontpage", DailyUsageTracker.EVENT_ACTIVITY_STOPPED, t0 + 780_000L),
            // Session 3: still active for 2 minutes up to now
            UsageEventRecord("com.reddit.frontpage", DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, t0 + 1_000_000L),
        )

        val totals = DailyUsageTracker.aggregateUsageMs(events, nowEpochMs = t0 + 1_120_000L)
        assertEquals(240_000L + 180_000L + 120_000L, totals["com.reddit.frontpage"])
    }
}
