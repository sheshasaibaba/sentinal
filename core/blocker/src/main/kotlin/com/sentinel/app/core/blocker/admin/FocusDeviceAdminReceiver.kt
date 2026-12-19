package com.sentinel.app.core.blocker.admin

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.sentinel.app.core.blocker.watchdog.WatchdogNotifier

class FocusDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Turning off Sentinel Uninstall Guard weakens Strict Lock. Finish the 9-step unlock inside Sentinel first."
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
