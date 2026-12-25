package com.sentinel.app.core.data.rewire

/**
 * Policy states evaluated for any target managed by Rewire Mode.
 */
enum class RewireState {
    ALLOWED,
    FRICTION_GATE,
    WEB_ONLY_WINDOW,
    COOLDOWN,
    HARD_BLOCK,
}

/**
 * 4-phase gradual habit-rewiring progression (no Day 1 hard-zero block).
 */
enum class RewirePhase(val level: Int) {
    /** Phase 1: Open-count caps, quiet hours, pre-open friction gate (countdown + 1-line intention). */
    PHASE_1(1),

    /** Phase 2: ~25–35% reduction; app blocked outside windows, web allowed in scheduled windows. */
    PHASE_2(2),

    /** Phase 3: 1–2 short windows / session caps + post-exit cooldown. */
    PHASE_3(3),

    /** Phase 4: Default hard block on app + web, optional office hours or limited passes. */
    PHASE_4(4);

    fun nextOrSame(): RewirePhase = when (this) {
        PHASE_1 -> PHASE_2
        PHASE_2 -> PHASE_3
        PHASE_3 -> PHASE_4
        PHASE_4 -> PHASE_4
    }

    companion object {
        fun fromLevel(level: Int): RewirePhase = entries.firstOrNull { it.level == level } ?: PHASE_1
    }
}

/**
 * Daily time window expressed in minutes from midnight [0, 1439].
 * Supports overnight wrap when [startMinuteOfDay] > [endMinuteOfDay].
 */
data class TimeWindow(
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
) {
    fun contains(minuteOfDay: Int): Boolean {
        val m = minuteOfDay.coerceIn(0, 1439)
        return if (startMinuteOfDay <= endMinuteOfDay) {
            m in startMinuteOfDay until endMinuteOfDay
        } else {
            m >= startMinuteOfDay || m < endMinuteOfDay
        }
    }

    companion object {
        fun encodeList(windows: List<TimeWindow>): String =
            windows.joinToString(",") { "${it.startMinuteOfDay}-${it.endMinuteOfDay}" }

        fun decodeList(raw: String): List<TimeWindow> {
            if (raw.isBlank()) return emptyList()
            return raw.split(",").mapNotNull { token ->
                val parts = token.trim().split("-")
                if (parts.size != 2) return@mapNotNull null
                val start = parts[0].toIntOrNull() ?: return@mapNotNull null
                val end = parts[1].toIntOrNull() ?: return@mapNotNull null
                TimeWindow(start.coerceIn(0, 1439), end.coerceIn(0, 1439))
            }
        }
    }
}

/**
 * Domain model for a single target (app package and/or associated web domains) in Rewire Mode.
 */
data class RewireSchedule(
    val targetId: String,
    val displayName: String,
    val packageName: String? = null,
    val domains: List<String> = emptyList(),
    val phase: RewirePhase = RewirePhase.PHASE_1,
    val phaseStartedAtMs: Long = 0L,
    val holdUntilEpochMs: Long = 0L,
    val openCountToday: Int = 0,
    val dailyOpenCap: Int = DEFAULT_PHASE1_OPEN_CAP,
    val quietHours: TimeWindow? = TimeWindow(22 * 60, 7 * 60),
    val allowedWindows: List<TimeWindow> = DEFAULT_PHASE2_WINDOWS,
    val sessionCapMinutes: Int = DEFAULT_SESSION_CAP_MINUTES,
    val cooldownMinutes: Int = DEFAULT_COOLDOWN_MINUTES,
    val dailyPassesMax: Int = DEFAULT_PHASE4_PASSES,
    val dailyPassesRemaining: Int = DEFAULT_PHASE4_PASSES,
    val activeSessionUntilEpochMs: Long = 0L,
    val lastExitEpochMs: Long = 0L,
    val lastResetDate: String = "",
    val enabled: Boolean = true,
) {
    fun matchesPackage(pkg: String): Boolean =
        enabled && !packageName.isNullOrBlank() && packageName.equals(pkg, ignoreCase = true)

    fun matchesDomain(domain: String): Boolean {
        if (!enabled || domains.isEmpty()) return false
        val normalized = domain.trim().lowercase().removeSuffix(".")
        return domains.any { d ->
            val candidate = d.trim().lowercase().removeSuffix(".")
            normalized == candidate || normalized.endsWith(".$candidate")
        }
    }

    fun primaryWebUrl(): String? = domains.firstOrNull()?.let { d ->
        val clean = d.trim().removePrefix("https://").removePrefix("http://")
        if (clean.isBlank()) null else "https://$clean"
    }

    companion object {
        const val DEFAULT_PHASE1_OPEN_CAP = 12
        const val DEFAULT_SESSION_CAP_MINUTES = 10
        const val DEFAULT_COOLDOWN_MINUTES = 20
        const val DEFAULT_PHASE4_PASSES = 2

        /** Default scheduled windows for Phase 2 (12:00–13:00 and 18:00–19:30). */
        val DEFAULT_PHASE2_WINDOWS: List<TimeWindow> = listOf(
            TimeWindow(12 * 60, 13 * 60),
            TimeWindow(18 * 60, 19 * 60 + 30),
        )

        /** Default shorter windows for Phase 3 (12:00–12:20 and 18:30–18:50). */
        val DEFAULT_PHASE3_WINDOWS: List<TimeWindow> = listOf(
            TimeWindow(12 * 60, 12 * 60 + 20),
            TimeWindow(18 * 60 + 30, 18 * 60 + 50),
        )
    }
}

/**
 * Output of [PolicyEvaluator] for a single enforcement check.
 */
data class RewireDecision(
    val targetId: String,
    val state: RewireState,
    val phase: RewirePhase,
    val reason: String,
    val countdownSeconds: Int = 0,
    val webFallbackUrl: String? = null,
    val cooldownRemainingSeconds: Long = 0L,
    val passesRemaining: Int = 0,
    val allowSlip: Boolean = true,
)

/**
 * Logged bypass or pass event (non-punitive).
 */
data class RewireBypassEvent(
    val targetId: String,
    val phase: RewirePhase,
    val reason: String,
    val intentionText: String,
    val isPass: Boolean,
    val heldPhase48h: Boolean,
    val timestampEpochMs: Long,
)
