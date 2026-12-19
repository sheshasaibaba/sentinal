package com.androidblocker.serious.core.blocker.watchdog

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import com.androidblocker.serious.core.blocker.vpn.FocusVpnService
import com.androidblocker.serious.core.data.datastore.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Boot & app-update watchdog:
 * 1. Auto-restarts the local DNS VPN if the user had it enabled and VPN consent is intact.
 * 2. Fires an urgent notification if Accessibility Service or Device Admin is disabled while
 *    Strict Lock or any Focus Schedule is enabled.
 */
class FocusWatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dataStore = SettingsDataStore(appContext)
                // Checkpoint any active 24h recovery timer immediately across reboots so zero progress is lost.
                dataStore.checkpointRecoveryTimer(
                    nowElapsedMs = SystemClock.elapsedRealtime(),
                    nowEpochMs = System.currentTimeMillis(),
                )
                val settings = dataStore.settings.first()

                if (settings.isVpnEnabled && VpnService.prepare(appContext) == null) {
                    runCatching { FocusVpnService.start(appContext) }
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
            } finally {
                pendingResult.finish()
            }
        }
    }
}
