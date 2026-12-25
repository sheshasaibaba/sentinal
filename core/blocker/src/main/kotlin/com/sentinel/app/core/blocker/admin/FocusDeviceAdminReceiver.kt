package com.sentinel.app.core.blocker.admin

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.util.Log
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.watchdog.WatchdogNotifier

class FocusDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        BlockerRuntimeBridge.cachedDeviceAdminActive = true
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        logSecurityState(context, "onDisableRequested")
        return if (BlockerRuntimeBridge.isDeviceAdminLocked()) {
            "Strict Lock is active. Turning off Sentinel Device Admin weakens tamper protection. Finish the unlock inside Sentinel first."
        } else {
            "Turning off Sentinel Device Admin removes uninstall friction until re-enabled."
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        BlockerRuntimeBridge.cachedDeviceAdminActive = false
        WatchdogNotifier.notifyProtectionDisabled(
            context = context.applicationContext,
            missingAccessibility = false,
            missingDeviceAdmin = true,
        )
    }

    companion object {
        fun componentName(context: Context): ComponentName {
            return ComponentName(context, FocusDeviceAdminReceiver::class.java)
        }

        /**
         * If Sentinel has been provisioned as Device Owner (e.g. power-user ADB setup),
         * enforces OS-kernel-level uninstall blocking tied directly to Strict Lock ON/OFF.
         * Safely no-ops on normal consumer installs.
         */
        fun syncDeviceOwnerUninstallBlock(context: Context, blocked: Boolean) {
            runCatching {
                val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
                if (dpm.isDeviceOwnerApp(context.packageName)) {
                    dpm.setUninstallBlocked(componentName(context), context.packageName, blocked)
                }
            }
        }

        fun logSecurityState(context: Context, source: String) {
            val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (!isDebuggable) return
            runCatching {
                val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return
                val adminComponent = componentName(context)
                val isDeviceOwner = dpm.isDeviceOwnerApp(context.packageName)
                val isAdminActive = dpm.isAdminActive(adminComponent)
                Log.d(TAG, "[$source] package=${context.packageName}")
                Log.d(TAG, "[$source] deviceOwner=$isDeviceOwner")
                Log.d(TAG, "[$source] adminActive=$isAdminActive")
                if (isDeviceOwner) {
                    Log.d(
                        TAG,
                        "[$source] uninstallBlocked=${dpm.isUninstallBlocked(adminComponent, context.packageName)}",
                    )
                }
            }
        }

        private const val TAG = "SentinelSecurity"
    }
}
