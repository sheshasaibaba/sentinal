package com.sentinel.app.core.data.schedule

import com.sentinel.app.core.data.model.FocusSchedule
import java.time.LocalDateTime
import java.util.Locale

/**
 * Pure, unit-testable evaluator for recurring Focus Profiles.
 * Properly handles both daytime windows (e.g. 09:00–17:00) and overnight wrap-around windows
 * (e.g. 22:00–07:00 where the post-midnight portion belongs to the previous day's schedule).
 */
object FocusScheduleEvaluator {

    fun isActiveAt(
        schedule: FocusSchedule,
        dayOfWeekIso: Int, // 1 = Monday .. 7 = Sunday
        minuteOfDay: Int,  // 0 .. 1439
    ): Boolean {
        if (!schedule.enabled || schedule.daysOfWeek.isEmpty()) return false
        if (dayOfWeekIso !in 1..7 || minuteOfDay !in 0..1439) return false
        val startMin = schedule.startHour * 60 + schedule.startMinute
        val endMin = schedule.endHour * 60 + schedule.endMinute
        if (startMin == endMin) return false

        return if (startMin < endMin) {
            // Same-day window: [startMin, endMin)
            dayOfWeekIso in schedule.daysOfWeek && minuteOfDay in startMin until endMin
        } else {
            // Overnight wrap-around window: [startMin..1440) on scheduled day OR [0..endMin) next day
            val activeTonight = dayOfWeekIso in schedule.daysOfWeek && minuteOfDay >= startMin
            val prevDayIso = if (dayOfWeekIso == 1) 7 else dayOfWeekIso - 1
            val activeFromLastNight = prevDayIso in schedule.daysOfWeek && minuteOfDay < endMin
            activeTonight || activeFromLastNight
        }
    }

    fun isActive(
        schedule: FocusSchedule,
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean = isActiveAt(
        schedule = schedule,
        dayOfWeekIso = now.dayOfWeek.value,
        minuteOfDay = now.hour * 60 + now.minute,
    )

    fun activeSchedule(
        schedules: List<FocusSchedule>,
        now: LocalDateTime = LocalDateTime.now(),
    ): FocusSchedule? = schedules.firstOrNull { isActive(it, now) }

    fun isAnyScheduleActive(
        schedules: List<FocusSchedule>,
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean = activeSchedule(schedules, now) != null

    fun formatWindow(schedule: FocusSchedule): String {
        val start = "%02d:%02d".format(Locale.US, schedule.startHour, schedule.startMinute)
        val end = "%02d:%02d".format(Locale.US, schedule.endHour, schedule.endMinute)
        return "$start – $end"
    }

    fun formatDays(daysOfWeek: Set<Int>): String = when {
        daysOfWeek == setOf(1, 2, 3, 4, 5, 6, 7) -> "Every day"
        daysOfWeek == setOf(1, 2, 3, 4, 5) -> "Mon–Fri"
        daysOfWeek == setOf(6, 7) -> "Sat–Sun"
        else -> {
            val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            daysOfWeek.sorted().mapNotNull { labels.getOrNull(it - 1) }.joinToString(", ")
        }
    }
}
