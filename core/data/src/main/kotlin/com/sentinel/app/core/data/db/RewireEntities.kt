package com.sentinel.app.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sentinel.app.core.data.rewire.RewirePhase
import com.sentinel.app.core.data.rewire.RewireSchedule
import com.sentinel.app.core.data.rewire.TimeWindow

@Entity(
    tableName = "rewire_schedules",
    indices = [
        Index(value = ["packageName"]),
        Index(value = ["enabled"]),
    ],
)
data class RewireScheduleEntity(
    @PrimaryKey val targetId: String,
    val displayName: String,
    val packageName: String?,
    val domainsCsv: String,
    val phaseLevel: Int,
    val phaseStartedAtMs: Long,
    val holdUntilEpochMs: Long,
    val openCountToday: Int,
    val dailyOpenCap: Int,
    val quietStartMinute: Int?,
    val quietEndMinute: Int?,
    val allowedWindowsEncoded: String,
    val sessionCapMinutes: Int,
    val cooldownMinutes: Int,
    val dailyPassesMax: Int,
    val dailyPassesRemaining: Int,
    val activeSessionUntilEpochMs: Long,
    val lastExitEpochMs: Long,
    val lastResetDate: String,
    val enabled: Boolean,
) {
    fun toDomain(): RewireSchedule = RewireSchedule(
        targetId = targetId,
        displayName = displayName,
        packageName = packageName,
        domains = domainsCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() },
        phase = RewirePhase.fromLevel(phaseLevel),
        phaseStartedAtMs = phaseStartedAtMs,
        holdUntilEpochMs = holdUntilEpochMs,
        openCountToday = openCountToday,
        dailyOpenCap = dailyOpenCap,
        quietHours = if (quietStartMinute != null && quietEndMinute != null) {
            TimeWindow(quietStartMinute, quietEndMinute)
        } else {
            null
        },
        allowedWindows = TimeWindow.decodeList(allowedWindowsEncoded),
        sessionCapMinutes = sessionCapMinutes,
        cooldownMinutes = cooldownMinutes,
        dailyPassesMax = dailyPassesMax,
        dailyPassesRemaining = dailyPassesRemaining,
        activeSessionUntilEpochMs = activeSessionUntilEpochMs,
        lastExitEpochMs = lastExitEpochMs,
        lastResetDate = lastResetDate,
        enabled = enabled,
    )

    companion object {
        fun fromDomain(schedule: RewireSchedule): RewireScheduleEntity = RewireScheduleEntity(
            targetId = schedule.targetId,
            displayName = schedule.displayName,
            packageName = schedule.packageName,
            domainsCsv = schedule.domains.joinToString(","),
            phaseLevel = schedule.phase.level,
            phaseStartedAtMs = schedule.phaseStartedAtMs,
            holdUntilEpochMs = schedule.holdUntilEpochMs,
            openCountToday = schedule.openCountToday,
            dailyOpenCap = schedule.dailyOpenCap,
            quietStartMinute = schedule.quietHours?.startMinuteOfDay,
            quietEndMinute = schedule.quietHours?.endMinuteOfDay,
            allowedWindowsEncoded = TimeWindow.encodeList(schedule.allowedWindows),
            sessionCapMinutes = schedule.sessionCapMinutes,
            cooldownMinutes = schedule.cooldownMinutes,
            dailyPassesMax = schedule.dailyPassesMax,
            dailyPassesRemaining = schedule.dailyPassesRemaining,
            activeSessionUntilEpochMs = schedule.activeSessionUntilEpochMs,
            lastExitEpochMs = schedule.lastExitEpochMs,
            lastResetDate = schedule.lastResetDate,
            enabled = schedule.enabled,
        )
    }
}

@Entity(
    tableName = "rewire_bypass_logs",
    indices = [
        Index(value = ["targetId"]),
        Index(value = ["timestampEpochMs"]),
    ],
)
data class RewireBypassLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val targetId: String,
    val phaseLevel: Int,
    val reason: String,
    val intentionText: String,
    val isPass: Boolean,
    val heldPhase48h: Boolean,
    val timestampEpochMs: Long,
)

@Entity(
    tableName = "rewire_policy_snapshots",
)
data class RewirePolicySnapshotEntity(
    @PrimaryKey val targetId: String,
    val stateName: String,
    val phaseLevel: Int,
    val reason: String,
    val webFallbackUrl: String?,
    val updatedAtMs: Long,
)
