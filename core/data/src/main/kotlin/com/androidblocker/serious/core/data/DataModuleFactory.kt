package com.androidblocker.serious.core.data

import android.content.Context
import com.androidblocker.serious.core.data.datastore.SettingsDataStore
import com.androidblocker.serious.core.data.db.BlockerDatabase
import com.androidblocker.serious.core.data.repository.BlocklistRepository
import com.androidblocker.serious.core.data.repository.DataStoreSettingsRepository
import com.androidblocker.serious.core.data.repository.RoomBlocklistRepository
import com.androidblocker.serious.core.data.repository.SettingsRepository

object DataModuleFactory {
    fun createBlocklistRepository(context: Context): BlocklistRepository {
        val db = BlockerDatabase.create(context)
        return RoomBlocklistRepository(db.blockerDao())
    }

    fun createSettingsRepository(context: Context): SettingsRepository {
        val dataStore = SettingsDataStore(context)
        return DataStoreSettingsRepository(dataStore)
    }
}
