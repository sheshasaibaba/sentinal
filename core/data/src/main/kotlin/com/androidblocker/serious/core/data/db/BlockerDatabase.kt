package com.androidblocker.serious.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.androidblocker.serious.core.data.model.BlockedTargetType

class BlockerTypeConverters {
    @TypeConverter
    fun fromTargetType(type: BlockedTargetType): String = type.name

    @TypeConverter
    fun toTargetType(raw: String): BlockedTargetType = BlockedTargetType.valueOf(raw)
}

@Database(
    entities = [
        AppLimitEntity::class,
        BlockedTargetEntity::class,
        BlockLogEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(BlockerTypeConverters::class)
abstract class BlockerDatabase : RoomDatabase() {
    abstract fun blockerDao(): BlockerDao

    companion object {
        private const val DB_NAME = "focusshield.db"

        fun create(context: Context): BlockerDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                BlockerDatabase::class.java,
                DB_NAME,
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
        }
    }
}
