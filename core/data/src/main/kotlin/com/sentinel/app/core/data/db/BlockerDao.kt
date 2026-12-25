package com.sentinel.app.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.sentinel.app.core.data.model.BlockedTargetType
import kotlinx.coroutines.flow.Flow

data class ResistedTargetRow(
    val target: String,
    val count: Int,
)

@Dao
interface BlockerDao {
    // --- App Limits ---
    @Query("SELECT * FROM app_limits ORDER BY appName ASC")
    fun observeAppLimits(): Flow<List<AppLimitEntity>>

    @Query("SELECT * FROM app_limits")
    suspend fun getAllAppLimitsSnapshot(): List<AppLimitEntity>

    @Query("SELECT * FROM app_limits WHERE packageName = :packageName LIMIT 1")
    suspend fun getAppLimit(packageName: String): AppLimitEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppLimit(entity: AppLimitEntity)

    @Query(
        "UPDATE app_limits SET usedMinutesToday = :usedMinutesToday, " +
            "lastResetDate = :lastResetDate, isBlocked = :isBlocked " +
            "WHERE packageName = :packageName",
    )
    suspend fun updateAppLimitUsage(
        packageName: String,
        usedMinutesToday: Int,
        lastResetDate: String,
        isBlocked: Boolean,
    ): Int

    @Transaction
    suspend fun setAppLimitAtomic(
        packageName: String,
        appName: String,
        dailyLimitMinutes: Int,
        usedMinutesToday: Int,
        todayDate: String,
    ) {
        val safeLimit = dailyLimitMinutes.coerceAtLeast(0)
        val existing = getAppLimit(packageName)
        val carriedUsage = if (existing != null && existing.lastResetDate >= todayDate) {
            existing.usedMinutesToday
        } else {
            0
        }
        val used = maxOf(usedMinutesToday, carriedUsage).coerceAtLeast(0)
        upsertAppLimit(
            AppLimitEntity(
                packageName = packageName,
                appName = appName,
                dailyLimitMinutes = safeLimit,
                usedMinutesToday = used,
                lastResetDate = maxOf(todayDate, existing?.lastResetDate ?: todayDate),
                isBlocked = safeLimit == 0 || used >= safeLimit,
            ),
        )
    }

    @Transaction
    suspend fun syncDailyAppUsageAtomic(
        usageMinutesByPackage: Map<String, Int>,
        todayDate: String,
    ) {
        val currentLimits = getAllAppLimitsSnapshot()
        for (entity in currentLimits) {
            // ISO dates compare lexicographically; only roll forward so moving the system clock
            // backwards cannot reset today's consumed allowance.
            val isNewDay = todayDate > entity.lastResetDate
            val reportedMinutes = usageMinutesByPackage[entity.packageName] ?: 0
            val nextUsed = if (isNewDay) {
                reportedMinutes.coerceAtLeast(0)
            } else {
                maxOf(entity.usedMinutesToday, reportedMinutes).coerceAtLeast(0)
            }
            val nextBlocked = entity.dailyLimitMinutes == 0 || nextUsed >= entity.dailyLimitMinutes
            if (isNewDay || nextUsed != entity.usedMinutesToday || nextBlocked != entity.isBlocked) {
                // Use UPDATE rather than REPLACE so concurrently deleted rows are never resurrected.
                updateAppLimitUsage(
                    packageName = entity.packageName,
                    usedMinutesToday = nextUsed,
                    lastResetDate = maxOf(todayDate, entity.lastResetDate),
                    isBlocked = nextBlocked,
                )
            }
        }
    }

    @Query("DELETE FROM app_limits WHERE packageName = :packageName")
    suspend fun deleteAppLimit(packageName: String)

    // --- Blocked Targets (Uninstalled Apps & Websites) ---
    @Query("SELECT * FROM blocked_targets ORDER BY createdAt DESC")
    fun observeAllBlockedTargets(): Flow<List<BlockedTargetEntity>>

    @Query("SELECT * FROM blocked_targets WHERE type = :type ORDER BY createdAt DESC")
    fun observeBlockedTargetsByType(type: BlockedTargetType): Flow<List<BlockedTargetEntity>>

    @Query("SELECT COUNT(*) FROM blocked_targets")
    suspend fun countBlockedTargets(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM blocked_targets WHERE LOWER(value) = LOWER(:value) AND type = :type)")
    suspend fun existsTargetIgnoreCase(value: String, type: BlockedTargetType): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBlockedTarget(entity: BlockedTargetEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBlockedTargets(entities: List<BlockedTargetEntity>)

    @Query("DELETE FROM blocked_targets WHERE id = :id")
    suspend fun deleteBlockedTarget(id: Long)

    // --- Block Logs ---
    @Query("SELECT * FROM block_logs WHERE target != '' ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 50): Flow<List<BlockLogEntity>>

    @Query("SELECT COUNT(*) FROM block_logs WHERE timestampEpochMs >= :sinceEpochMs")
    fun observeBlockCountSince(sinceEpochMs: Long): Flow<Int>

    @Query(
        "SELECT COUNT(*) FROM block_logs " +
            "WHERE timestampEpochMs >= :sinceEpochMs AND source IN ('DNS_VPN', 'ACCESSIBILITY_BROWSER')",
    )
    fun observeWebsiteBlockCountSince(sinceEpochMs: Long): Flow<Int>

    @Query(
        "SELECT COUNT(*) FROM block_logs " +
            "WHERE timestampEpochMs >= :sinceEpochMs AND source IN ('APP_TIMER', 'ACCESSIBILITY_PLAY_STORE')",
    )
    fun observeAppBlockCountSince(sinceEpochMs: Long): Flow<Int>

    @Query(
        "SELECT target, COUNT(*) AS count FROM block_logs " +
            "WHERE timestampEpochMs >= :sinceEpochMs AND target != '' " +
            "GROUP BY target ORDER BY count DESC LIMIT :limit",
    )
    fun observeMostResistedTargets(sinceEpochMs: Long, limit: Int = 4): Flow<List<ResistedTargetRow>>

    @Insert
    suspend fun insertLog(entity: BlockLogEntity)

    @Query(
        "DELETE FROM block_logs WHERE id NOT IN " +
            "(SELECT id FROM block_logs ORDER BY timestampEpochMs DESC LIMIT :keep)",
    )
    suspend fun pruneLogs(keep: Int)

    @Query("UPDATE block_logs SET target = '' WHERE target != ''")
    suspend fun redactLogDetails()

    @Query("DELETE FROM block_logs")
    suspend fun clearLogs()
}
