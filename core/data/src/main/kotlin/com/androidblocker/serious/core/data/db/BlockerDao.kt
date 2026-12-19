package com.androidblocker.serious.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.androidblocker.serious.core.data.model.BlockedTargetType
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppLimit(entity: AppLimitEntity)

    @Query("DELETE FROM app_limits WHERE packageName = :packageName")
    suspend fun deleteAppLimit(packageName: String)

    // --- Blocked Targets (Uninstalled Apps & Websites) ---
    @Query("SELECT * FROM blocked_targets ORDER BY createdAt DESC")
    fun observeAllBlockedTargets(): Flow<List<BlockedTargetEntity>>

    @Query("SELECT * FROM blocked_targets WHERE type = :type ORDER BY createdAt DESC")
    fun observeBlockedTargetsByType(type: BlockedTargetType): Flow<List<BlockedTargetEntity>>

    @Query("SELECT COUNT(*) FROM blocked_targets")
    suspend fun countBlockedTargets(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBlockedTarget(entity: BlockedTargetEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBlockedTargets(entities: List<BlockedTargetEntity>)

    @Query("DELETE FROM blocked_targets WHERE id = :id")
    suspend fun deleteBlockedTarget(id: Long)

    // --- Block Logs ---
    @Query("SELECT * FROM block_logs ORDER BY timestampEpochMs DESC LIMIT :limit")
    fun observeRecentLogs(limit: Int = 50): Flow<List<BlockLogEntity>>

    @Query("SELECT COUNT(*) FROM block_logs WHERE timestampEpochMs >= :sinceEpochMs")
    fun observeBlockCountSince(sinceEpochMs: Long): Flow<Int>

    @Query(
        "SELECT target, COUNT(*) AS count FROM block_logs " +
            "WHERE timestampEpochMs >= :sinceEpochMs " +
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

    @Query("DELETE FROM block_logs")
    suspend fun clearLogs()
}
