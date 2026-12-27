package com.sentinel.app.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RewireDao {

    @Query("SELECT * FROM rewire_schedules ORDER BY displayName ASC")
    fun observeAllSchedules(): Flow<List<RewireScheduleEntity>>

    @Query("SELECT * FROM rewire_schedules WHERE enabled = 1")
    fun observeEnabledSchedules(): Flow<List<RewireScheduleEntity>>

    @Query("SELECT * FROM rewire_schedules")
    suspend fun getAllSchedules(): List<RewireScheduleEntity>

    @Query("SELECT * FROM rewire_schedules WHERE targetId = :targetId LIMIT 1")
    suspend fun getScheduleById(targetId: String): RewireScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSchedule(entity: RewireScheduleEntity)

    @Query("DELETE FROM rewire_schedules WHERE targetId = :targetId")
    suspend fun deleteSchedule(targetId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBypassLog(log: RewireBypassLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: RewirePolicySnapshotEntity)

    @Query("DELETE FROM rewire_policy_snapshots WHERE targetId = :targetId")
    suspend fun deleteSnapshot(targetId: String)
}
