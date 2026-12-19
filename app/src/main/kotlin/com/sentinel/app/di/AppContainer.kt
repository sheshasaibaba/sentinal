package com.sentinel.app.di

import android.content.Context
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.data.DataModuleFactory
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.ui.overlay.BlockedOverlayActivity
import com.sentinel.app.util.InstalledAppsProvider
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
