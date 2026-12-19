package com.androidblocker.serious.di

import android.content.Context
import com.androidblocker.serious.core.blocker.BlockerRuntimeBridge
import com.androidblocker.serious.core.data.DataModuleFactory
import com.androidblocker.serious.core.data.repository.BlocklistRepository
import com.androidblocker.serious.core.data.repository.SettingsRepository
import com.androidblocker.serious.ui.overlay.BlockedOverlayActivity
import com.androidblocker.serious.util.InstalledAppsProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val blocklistRepository: BlocklistRepository =
        DataModuleFactory.createBlocklistRepository(context)
    val settingsRepository: SettingsRepository =
        DataModuleFactory.createSettingsRepository(context)
    val installedAppsProvider: InstalledAppsProvider =
        InstalledAppsProvider(context.applicationContext)

    init {
        BlockerRuntimeBridge.blocklistRepository = blocklistRepository
        BlockerRuntimeBridge.settingsRepository = settingsRepository
        BlockerRuntimeBridge.overlayLauncher = BlockedOverlayActivity::launch

        appScope.launch {
            settingsRepository.migrateLegacyCredentials()
            blocklistRepository.seedDefaultsIfEmpty()
        }
    }
}
