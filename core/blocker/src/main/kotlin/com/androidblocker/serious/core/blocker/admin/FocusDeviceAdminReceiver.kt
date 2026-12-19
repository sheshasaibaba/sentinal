package com.androidblocker.serious.core.blocker.admin

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.androidblocker.serious.core.blocker.watchdog.WatchdogNotifier

class FocusDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Disabling Sentinel Uninstall Guard weakens Strict Anti-Tamper Lock. Complete the 8-Layer Unlock Gauntlet first."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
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
    }
}
