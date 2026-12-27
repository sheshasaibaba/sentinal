package com.sentinel.app.di

import android.content.Context
import android.util.Log
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.admin.FocusDeviceAdminReceiver
import com.sentinel.app.core.data.DataModuleFactory
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.ui.overlay.BlockedOverlayActivity
import com.sentinel.app.util.InstalledAppsProvider
import com.sentinel.app.worker.RewirePhaseWorker
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught exception in AppContainer scope", throwable)
    }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    val blocklistRepository: BlocklistRepository =
        DataModuleFactory.createBlocklistRepository(appContext)
    val rewireRepository: RewireRepository =
        DataModuleFactory.createRewireRepository(appContext)
    val settingsRepository: SettingsRepository =
        DataModuleFactory.createSettingsRepository(appContext)
    val installedAppsProvider: InstalledAppsProvider =
        InstalledAppsProvider(appContext)

    init {
        BlockerRuntimeBridge.blocklistRepository = blocklistRepository
        BlockerRuntimeBridge.rewireRepository = rewireRepository
        BlockerRuntimeBridge.settingsRepository = settingsRepository
        BlockerRuntimeBridge.overlayLauncher = BlockedOverlayActivity::launch
        BlockerRuntimeBridge.rewireGateLauncher = BlockedOverlayActivity::launchRewireGate
        BlockerRuntimeBridge.isDeviceAdminLocked = {
            BlockerRuntimeBridge.latestSettings.get()?.isStrictAntiTamperEnforced() == true
        }

        // Keep BlockerRuntimeBridge.latestRewireSchedules hot for zero-IO service checks.
        appScope.launch {
            rewireRepository.enabledSchedules.collect { schedules ->
                BlockerRuntimeBridge.latestRewireSchedules.set(schedules)
            }
        }

        // Schedule daily Rewire Mode phase evaluation off the main thread.
        appScope.launch {
            RewirePhaseWorker.scheduleDaily(appContext)
        }

        // Keep BlockerRuntimeBridge.latestSettings hot so services, receivers, and overlays
        // have an immediate consistent snapshot without waiting on a fresh DataStore read.
        appScope.launch {
            settingsRepository.settings.collect { settings ->
                BlockerRuntimeBridge.latestSettings.set(settings)
                FocusDeviceAdminReceiver.syncDeviceOwnerUninstallBlock(
                    context = appContext,
                    blocked = settings.isStrictAntiTamperEnforced(),
                )
            }
        }

        appScope.launch {
            runCatching { settingsRepository.migrateLegacyCredentials() }
                .onFailure { Log.e(TAG, "Legacy credential migration failed", it) }

            runCatching {
                if (!settingsRepository.hasSeededDefaults()) {
                    blocklistRepository.seedDefaultsIfEmpty()
                    settingsRepository.markDefaultsSeeded()
                }
            }.onFailure { Log.e(TAG, "Initial default blocklist seeding failed", it) }
        }
    }

    private companion object {
        const val TAG = "SentinelAppContainer"
    }
}
