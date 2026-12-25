package com.sentinel.app.core.data

import android.content.Context
import com.sentinel.app.core.data.datastore.SettingsDataStore
import com.sentinel.app.core.data.db.BlockerDatabase
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.DataStoreSettingsRepository
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.RoomBlocklistRepository
import com.sentinel.app.core.data.repository.RoomRewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository

object DataModuleFactory {
    fun createBlocklistRepository(context: Context): BlocklistRepository {
        val db = BlockerDatabase.create(context)
        return RoomBlocklistRepository(db.blockerDao())
    }

    fun createRewireRepository(context: Context): RewireRepository {
        val db = BlockerDatabase.create(context)
        return RoomRewireRepository(db.rewireDao())
    }

    fun createSettingsRepository(context: Context): SettingsRepository {
        val dataStore = SettingsDataStore(context)
        return DataStoreSettingsRepository(dataStore)
    }
}
