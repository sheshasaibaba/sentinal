package com.sentinel.app.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sentinel.app.core.data.model.BlockedTargetType

class BlockerTypeConverters {
    @TypeConverter
    fun fromTargetType(type: BlockedTargetType): String = type.name

    @TypeConverter
    fun toTargetType(raw: String): BlockedTargetType =
        runCatching { BlockedTargetType.valueOf(raw) }.getOrDefault(BlockedTargetType.WEBSITE)
}

@Database(
    entities = [
        AppLimitEntity::class,
        BlockedTargetEntity::class,
        BlockLogEntity::class,
        RewireScheduleEntity::class,
        RewireBypassLogEntity::class,
        RewirePolicySnapshotEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(BlockerTypeConverters::class)
abstract class BlockerDatabase : RoomDatabase() {
    abstract fun blockerDao(): BlockerDao
    abstract fun rewireDao(): RewireDao

    companion object {
        private const val DB_NAME = "focusshield.db"

        /**
         * Non-destructive migration from pre-v2 (version 1) installs to version 2.
         * Preserves all existing app limits, blocked targets, and block logs, deduplicating
         * any legacy duplicate `(value, type)` rows before creating the unique index.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_limits` (
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `dailyLimitMinutes` INTEGER NOT NULL,
                        `usedMinutesToday` INTEGER NOT NULL,
                        `lastResetDate` TEXT NOT NULL,
                        `isBlocked` INTEGER NOT NULL,
                        PRIMARY KEY(`packageName`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `blocked_targets` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `value` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    DELETE FROM `blocked_targets`
                    WHERE `id` NOT IN (
                        SELECT MIN(`id`) FROM `blocked_targets` GROUP BY `value`, `type`
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_blocked_targets_value_type`
                    ON `blocked_targets` (`value`, `type`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `block_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `target` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_block_logs_timestampEpochMs`
                    ON `block_logs` (`timestampEpochMs`)
                    """.trimIndent(),
                )
            }
        }

        /**
         * Non-destructive migration from v2 to v3 adding Rewire Mode tables.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rewire_schedules` (
                        `targetId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `packageName` TEXT,
                        `domainsCsv` TEXT NOT NULL,
                        `phaseLevel` INTEGER NOT NULL,
                        `phaseStartedAtMs` INTEGER NOT NULL,
                        `holdUntilEpochMs` INTEGER NOT NULL,
                        `openCountToday` INTEGER NOT NULL,
                        `dailyOpenCap` INTEGER NOT NULL,
                        `quietStartMinute` INTEGER,
                        `quietEndMinute` INTEGER,
                        `allowedWindowsEncoded` TEXT NOT NULL,
                        `sessionCapMinutes` INTEGER NOT NULL,
                        `cooldownMinutes` INTEGER NOT NULL,
                        `dailyPassesMax` INTEGER NOT NULL,
                        `dailyPassesRemaining` INTEGER NOT NULL,
                        `activeSessionUntilEpochMs` INTEGER NOT NULL,
                        `lastExitEpochMs` INTEGER NOT NULL,
                        `lastResetDate` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        PRIMARY KEY(`targetId`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_rewire_schedules_packageName`
                    ON `rewire_schedules` (`packageName`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_rewire_schedules_enabled`
                    ON `rewire_schedules` (`enabled`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rewire_bypass_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `targetId` TEXT NOT NULL,
                        `phaseLevel` INTEGER NOT NULL,
                        `reason` TEXT NOT NULL,
                        `intentionText` TEXT NOT NULL,
                        `isPass` INTEGER NOT NULL,
                        `heldPhase48h` INTEGER NOT NULL,
                        `timestampEpochMs` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_rewire_bypass_logs_targetId`
                    ON `rewire_bypass_logs` (`targetId`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE INDEX IF NOT EXISTS `index_rewire_bypass_logs_timestampEpochMs`
                    ON `rewire_bypass_logs` (`timestampEpochMs`)
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rewire_policy_snapshots` (
                        `targetId` TEXT NOT NULL,
                        `stateName` TEXT NOT NULL,
                        `phaseLevel` INTEGER NOT NULL,
                        `reason` TEXT NOT NULL,
                        `webFallbackUrl` TEXT,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`targetId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        @Volatile
        private var instance: BlockerDatabase? = null

        fun getInstance(context: Context): BlockerDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BlockerDatabase::class.java,
                    DB_NAME,
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }

        fun create(context: Context): BlockerDatabase = getInstance(context)
    }
}
