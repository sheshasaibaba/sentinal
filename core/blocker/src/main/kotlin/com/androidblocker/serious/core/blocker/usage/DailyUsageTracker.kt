package com.androidblocker.serious.core.blocker.usage

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.util.Calendar

/**
 * Pure JVM-testable projection of a [UsageEvents.Event] for foreground-session accounting.
 */
data class UsageEventRecord(
    val packageName: String?,
    val eventType: Int,
    val timeStamp: Long,
)

/**
 * Zero-polling, on-demand UsageStatsManager.queryEvents() foreground tracker.
 * Computes exact foreground milliseconds / minutes since local midnight for tracked packages,
 * closing active sessions on SCREEN_NON_INTERACTIVE / KEYGUARD_SHOWN so lock-screen time is
 * never charged against an app's daily allowance.
 */
object DailyUsageTracker {

    // Mirrors UsageEvents.Event constants so pure JVM unit tests can run without Robolectric.
    internal const val EVENT_MOVE_TO_FOREGROUND = 1
    internal const val EVENT_MOVE_TO_BACKGROUND = 2
    internal const val EVENT_SCREEN_NON_INTERACTIVE = 16
    internal const val EVENT_KEYGUARD_SHOWN = 17
    internal const val EVENT_ACTIVITY_STOPPED = 23

    fun queryTodayUsageMinutes(
        context: Context,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Map<String, Int> = queryTodayUsageMs(context, nowEpochMs).mapValues { (_, ms) ->
        (ms / 60_000L).toInt()
    }

    fun queryTodayUsageMs(
        context: Context,
        nowEpochMs: Long = System.currentTimeMillis(),
        targetPackage: String? = null,
    ): Map<String, Long> {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyMap()

        val startOfDay = Calendar.getInstance().apply {
            timeInMillis = nowEpochMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val events = runCatching {
            manager.queryEvents(startOfDay, nowEpochMs)
        }.getOrNull() ?: return emptyMap()

        val records = ArrayList<UsageEventRecord>(256)
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val type = event.eventType
            // Keep screen-off / keyguard events regardless of packageName so active sessions close.
            val isScreenClose = type == EVENT_SCREEN_NON_INTERACTIVE || type == EVENT_KEYGUARD_SHOWN
            val pkg = event.packageName
            if (!isScreenClose && targetPackage != null && pkg != targetPackage) continue
            records.add(UsageEventRecord(packageName = pkg, eventType = type, timeStamp = event.timeStamp))
        }

        return aggregateUsageMs(records, nowEpochMs)
    }

    /**
     * Pure aggregation function for unit testing and production use.
     * Closes all open foreground sessions on [EVENT_SCREEN_NON_INTERACTIVE] or [EVENT_KEYGUARD_SHOWN].
     */
    internal fun aggregateUsageMs(
        events: List<UsageEventRecord>,
        nowEpochMs: Long,
    ): Map<String, Long> {
        val activeStarts = HashMap<String, Long>()
        val totalsMs = HashMap<String, Long>()

        for (event in events) {
            when (event.eventType) {
                EVENT_MOVE_TO_FOREGROUND -> {
                    val pkg = event.packageName ?: continue
                    // Keep earliest active start if duplicate resume arrives without pause
                    activeStarts.putIfAbsent(pkg, event.timeStamp)
                }
                EVENT_MOVE_TO_BACKGROUND,
                EVENT_ACTIVITY_STOPPED -> {
                    val pkg = event.packageName ?: continue
                    val start = activeStarts.remove(pkg)
                    if (start != null && event.timeStamp > start) {
                        totalsMs[pkg] = (totalsMs[pkg] ?: 0L) + (event.timeStamp - start)
                    }
                }
                EVENT_SCREEN_NON_INTERACTIVE,
                EVENT_KEYGUARD_SHOWN -> {
                    // Screen turned off or device locked: close all active foreground sessions.
                    for ((pkg, start) in activeStarts) {
                        if (event.timeStamp > start) {
                            totalsMs[pkg] = (totalsMs[pkg] ?: 0L) + (event.timeStamp - start)
                        }
                    }
                    activeStarts.clear()
                }
            }
        }

        // Attribute currently foreground session up to now
        for ((pkg, start) in activeStarts) {
            if (nowEpochMs > start) {
                totalsMs[pkg] = (totalsMs[pkg] ?: 0L) + (nowEpochMs - start)
            }
        }

        return totalsMs
    }
}
