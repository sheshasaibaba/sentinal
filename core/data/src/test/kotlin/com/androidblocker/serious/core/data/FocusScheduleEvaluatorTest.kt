package com.androidblocker.serious.core.data

import com.androidblocker.serious.core.data.datastore.SettingsDataStore
import com.androidblocker.serious.core.data.model.FocusSchedule
import com.androidblocker.serious.core.data.model.FocusShieldSettings
import com.androidblocker.serious.core.data.schedule.FocusScheduleEvaluator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class FocusScheduleEvaluatorTest {

    @Test
    fun `daytime schedule matches only configured days and half-open minute range`() {
        val deepWork = FocusSchedule(
            id = "deep_work",
            name = "Deep Work",
            startHour = 9,
            startMinute = 0,
            endHour = 17,
            endMinute = 0,
            daysOfWeek = setOf(1, 2, 3, 4, 5), // Mon-Fri
            enabled = true,
        )

        assertTrue(FocusScheduleEvaluator.isActiveAt(deepWork, dayOfWeekIso = 1, minuteOfDay = 9 * 60))
        assertTrue(FocusScheduleEvaluator.isActiveAt(deepWork, dayOfWeekIso = 5, minuteOfDay = 16 * 60 + 59))
        assertFalse(FocusScheduleEvaluator.isActiveAt(deepWork, dayOfWeekIso = 1, minuteOfDay = 8 * 60 + 59))
        assertFalse(FocusScheduleEvaluator.isActiveAt(deepWork, dayOfWeekIso = 1, minuteOfDay = 17 * 60))
        // Saturday is excluded
        assertFalse(FocusScheduleEvaluator.isActiveAt(deepWork, dayOfWeekIso = 6, minuteOfDay = 12 * 60))
    }

    @Test
    fun `overnight schedule wraps accurately past midnight using previous day`() {
        val weeknightBedtime = FocusSchedule(
            id = "bedtime",
            name = "Bedtime",
            startHour = 22,
            startMinute = 0,
            endHour = 7,
            endMinute = 0,
            daysOfWeek = setOf(1, 2, 3, 4, 5), // Mon-Fri nights
            enabled = true,
        )

        // Monday 22:00 -> active
        assertTrue(FocusScheduleEvaluator.isActiveAt(weeknightBedtime, dayOfWeekIso = 1, minuteOfDay = 22 * 60))
        // Saturday 03:00 (continuation of Friday night) -> active
        assertTrue(FocusScheduleEvaluator.isActiveAt(weeknightBedtime, dayOfWeekIso = 6, minuteOfDay = 3 * 60))
        // Saturday 07:00 -> ended
        assertFalse(FocusScheduleEvaluator.isActiveAt(weeknightBedtime, dayOfWeekIso = 6, minuteOfDay = 7 * 60))
        // Saturday 23:00 (Saturday night not scheduled) -> inactive
        assertFalse(FocusScheduleEvaluator.isActiveAt(weeknightBedtime, dayOfWeekIso = 6, minuteOfDay = 23 * 60))
        // Sunday 02:00 (Saturday night was not scheduled) -> inactive
        assertFalse(FocusScheduleEvaluator.isActiveAt(weeknightBedtime, dayOfWeekIso = 7, minuteOfDay = 2 * 60))
    }

    @Test
    fun `disabled schedule never activates and settings effective strict lock respects live schedule`() {
        val disabled = FocusSchedule.DEFAULTS.first().copy(enabled = false)
        assertFalse(FocusScheduleEvaluator.isActiveAt(disabled, dayOfWeekIso = 1, minuteOfDay = 11 * 60))

        val enabledDeepWork = FocusSchedule.DEFAULTS.map {
            if (it.id == "deep_work") it.copy(enabled = true) else it
        }
        val settings = FocusShieldSettings(
            isStrictLockEnabled = false,
            schedules = enabledDeepWork,
            streakStartDateIso = "2026-12-12",
        )
        // Monday 2026-12-14 at 10:30 -> Deep Work active
        val mondayMorning = LocalDateTime.of(2026, 12, 14, 10, 30)
        assertNotNull(settings.activeSchedule(mondayMorning))
        assertTrue(settings.isEffectiveStrictLockActive(mondayMorning))
        assertTrue(settings.isStrictAntiTamperEnforced(nowElapsedMs = 5_000L, now = mondayMorning))

        // Monday 2026-12-14 at 19:00 -> outside Deep Work
        val mondayEvening = LocalDateTime.of(2026, 12, 14, 19, 0)
        assertNull(settings.activeSchedule(mondayEvening))
        assertFalse(settings.isEffectiveStrictLockActive(mondayEvening))

        // Streak calculation (Dec 12 -> Dec 18 inclusive = 7 days)
        assertEquals(7, settings.focusStreakDays(today = LocalDate.of(2026, 12, 18)))
    }

    @Test
    fun `schedule serialization round-trips enabled flags and custom hours`() {
        val customized = FocusSchedule.DEFAULTS.map { s ->
            when (s.id) {
                "deep_work" -> s.copy(enabled = true, startHour = 8, endHour = 18)
                "bedtime" -> s.copy(enabled = true, startHour = 23, endHour = 6)
                else -> s
            }
        }
        val encoded = SettingsDataStore.encodeSchedules(customized)
        val decoded = SettingsDataStore.decodeSchedules(encoded)
        assertEquals(customized, decoded)
    }
}
