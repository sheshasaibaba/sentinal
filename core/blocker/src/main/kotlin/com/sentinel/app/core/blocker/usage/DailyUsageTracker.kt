package com.sentinel.app.core.blocker.usage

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
    val className: String? = null,
)

/**
 * Zero-polling, on-demand UsageStatsManager.queryEvents() foreground tracker.
 * Computes exact foreground milliseconds / minutes since local midnight for tracked packages:
 * - Tracks active activities per (packageName, className) so multi-activity transitions
 *   (A:PAUSED -> B:RESUMED -> A:STOPPED) never close Activity B's active session.
 * - Looks back before midnight to capture sessions already running at 00:00:00 (clamped to startOfDay).
 * - Closes active sessions on SCREEN_NON_INTERACTIVE, KEYGUARD_SHOWN, and DEVICE_SHUTDOWN.
 */
object DailyUsageTracker {

    // Mirrors UsageEvents.Event constants so pure JVM unit tests can run without Robolectric.
    internal const val EVENT_MOVE_TO_FOREGROUND = 1
    internal const val EVENT_MOVE_TO_BACKGROUND = 2
    internal const val EVENT_SCREEN_NON_INTERACTIVE = 16
    internal const val EVENT_KEYGUARD_SHOWN = 17
    internal const val EVENT_ACTIVITY_STOPPED = 23
    internal const val EVENT_DEVICE_SHUTDOWN = 26

    private const val MIDNIGHT_LOOKBACK_MS = 6L * 60L * 60L * 1000L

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

        val queryStart = (startOfDay - MIDNIGHT_LOOKBACK_MS).coerceAtLeast(0L)
        val events = runCatching {
            manager.queryEvents(queryStart, nowEpochMs)
        }.getOrNull() ?: return emptyMap()

        val records = ArrayList<UsageEventRecord>(256)
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val type = event.eventType
            // Keep screen-off / keyguard / shutdown events regardless of packageName so active sessions close.
            val isSystemClose = type == EVENT_SCREEN_NON_INTERACTIVE ||
                type == EVENT_KEYGUARD_SHOWN ||
                type == EVENT_DEVICE_SHUTDOWN
            val pkg = event.packageName
            if (!isSystemClose && targetPackage != null && pkg != targetPackage) continue
            records.add(
                UsageEventRecord(
                    packageName = pkg,
                    eventType = type,
                    timeStamp = event.timeStamp,
                    className = event.className,
                ),
            )
        }

        return aggregateUsageMs(records, nowEpochMs, windowStartMs = startOfDay)
    }

    /**
     * Pure aggregation function for unit testing and production use.
     * Tracks active activities per package so sibling `ACTIVITY_STOPPED` events never drop an
     * active resumed activity, and clamps all accounted time to `[windowStartMs, nowEpochMs]`.
     */
    internal fun aggregateUsageMs(
        events: List<UsageEventRecord>,
        nowEpochMs: Long,
        windowStartMs: Long = 0L,
    ): Map<String, Long> {
        // Per-package active activity set -> package-level foreground interval start timestamp.
        val activeActivitiesByPkg = HashMap<String, MutableSet<String>>()
        val activePackageStart = HashMap<String, Long>()
        val totalsMs = HashMap<String, Long>()

        fun addDuration(pkg: String, startTs: Long, endTs: Long) {
            val effectiveStart = maxOf(startTs, windowStartMs)
            if (endTs > effectiveStart) {
                totalsMs[pkg] = (totalsMs[pkg] ?: 0L) + (endTs - effectiveStart)
            }
        }

        fun closeAll(endTs: Long) {
            for ((pkg, start) in activePackageStart) {
                addDuration(pkg, start, endTs)
            }
            activePackageStart.clear()
            activeActivitiesByPkg.clear()
        }

        for (event in events) {
            when (event.eventType) {
                EVENT_MOVE_TO_FOREGROUND -> {
                    val pkg = event.packageName ?: continue
                    val activityKey = event.className.orEmpty()
                    activeActivitiesByPkg.getOrPut(pkg) { HashSet() }.add(activityKey)
                    activePackageStart.putIfAbsent(pkg, event.timeStamp)
                }
                EVENT_MOVE_TO_BACKGROUND,
                EVENT_ACTIVITY_STOPPED -> {
                    val pkg = event.packageName ?: continue
                    val activityKey = event.className.orEmpty()
                    val activeSet = activeActivitiesByPkg[pkg] ?: continue
                    val removed = activeSet.remove(activityKey) ||
                        (activityKey.isEmpty() && activeSet.isNotEmpty().also { activeSet.clear() })
                    if (removed && activeSet.isEmpty()) {
                        activeActivitiesByPkg.remove(pkg)
                        val start = activePackageStart.remove(pkg)
                        if (start != null) addDuration(pkg, start, event.timeStamp)
                    }
                }
                EVENT_SCREEN_NON_INTERACTIVE,
                EVENT_KEYGUARD_SHOWN,
                EVENT_DEVICE_SHUTDOWN -> {
                    closeAll(event.timeStamp)
                }
            }
        }

        // Attribute currently foreground sessions up to now
        for ((pkg, start) in activePackageStart) {
            addDuration(pkg, start, nowEpochMs)
        }

        return totalsMs
    }
}
