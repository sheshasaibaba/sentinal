package com.androidblocker.serious.core.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.androidblocker.serious.core.data.model.BlockedTargetType

@Entity(tableName = "app_limits")
data class AppLimitEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val dailyLimitMinutes: Int,
    val usedMinutesToday: Int = 0,
    val lastResetDate: String,
    val isBlocked: Boolean = false,
)

@Entity(
    tableName = "blocked_targets",
    indices = [Index(value = ["value", "type"], unique = true)],
)
data class BlockedTargetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val value: String,
    val type: BlockedTargetType,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "block_logs",
    indices = [Index(value = ["timestampEpochMs"])],
)
data class BlockLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val target: String,
    val source: String,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)
