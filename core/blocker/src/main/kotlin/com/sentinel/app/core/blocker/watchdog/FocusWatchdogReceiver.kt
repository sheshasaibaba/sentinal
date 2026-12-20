package com.sentinel.app.core.blocker.watchdog

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.admin.FocusDeviceAdminReceiver
import com.sentinel.app.core.blocker.vpn.FocusVpnService
import com.sentinel.app.core.data.datastore.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Boot & app-update watchdog:
 * 1. Checkpoints any active 24h recovery timer across reboots.
 * 2. Attempts to auto-restart the local DNS VPN if enabled and consented; on Android 15+ where
 *    starting a specialUse FGS from BOOT_COMPLETED is restricted, posts a 1-tap resume notification.
 * 3. Fires an urgent notification if Accessibility Service or Device Admin is disabled while
 *    Strict Lock or any Focus Schedule is enabled.
 */
class FocusWatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)
        scope.launch {
            try {
                withTimeoutOrNull(RECEIVER_TIMEOUT_MS) {
                    val repo = BlockerRuntimeBridge.settingsRepository
                    val settings = if (repo != null) {
                        repo.checkpointRecoveryTimer()
                        repo.settings.first()
                    } else {
                        val dataStore = SettingsDataStore(appContext)
                        dataStore.checkpointRecoveryTimer(
                            nowElapsedMs = SystemClock.elapsedRealtime(),
                            nowEpochMs = System.currentTimeMillis(),
                        )
                        dataStore.settings.first()
                    }

                    FocusDeviceAdminReceiver.syncDeviceOwnerUninstallBlock(
                        context = appContext,
                        blocked = settings.isStrictAntiTamperEnforced(),
                    )

                    if (settings.isVpnEnabled && VpnService.prepare(appContext) == null) {
                        val started = runCatching { FocusVpnService.start(appContext) }.isSuccess
                        if (!started) {
                            // Android 15+ may block specialUse FGS start from BOOT_COMPLETED;
                            // prompt user with a 1-tap notification (or Always-on VPN).
                            WatchdogNotifier.notifyVpnResumeRequired(appContext)
                        }
                    }

                    val protectionExpected = settings.isStrictLockEnabled || settings.schedules.any { it.enabled }
                    if (protectionExpected) {
                        val missingA11y = !WatchdogNotifier.isAccessibilityEnabled(appContext)
                        val missingAdmin = !WatchdogNotifier.isDeviceAdminActive(appContext)
                        if (missingA11y || missingAdmin) {
                            WatchdogNotifier.notifyProtectionDisabled(
                                context = appContext,
                                missingAccessibility = missingA11y,
                                missingDeviceAdmin = missingAdmin,
                            )
                        }
                    }
                }
            } finally {
                scope.cancel()
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val RECEIVER_TIMEOUT_MS = 8_000L
    }
}
