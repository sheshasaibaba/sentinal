package com.sentinel.app.core.blocker.watchdog

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.sentinel.app.core.blocker.R
import com.sentinel.app.core.blocker.accessibility.BlockerAccessibilityService
import com.sentinel.app.core.blocker.admin.FocusDeviceAdminReceiver

/**
 * Fires urgent, high-priority alerts if FocusShield's Accessibility Guard or Device Admin
 * protection is disabled while Strict Lock or a Focus Schedule is active.
 */
object WatchdogNotifier {
    private const val CHANNEL_ID = "focusshield_watchdog_alerts"
    private const val ALERT_NOTIFICATION_ID = 3001
    private const val VPN_RESUME_NOTIFICATION_ID = 3002

    fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val expected = "${context.packageName}/${BlockerAccessibilityService::class.java.name}"
        val shortExpected = "${context.packageName}/.accessibility.BlockerAccessibilityService"
        return enabled.split(':').any {
            it.equals(expected, ignoreCase = true) || it.equals(shortExpected, ignoreCase = true)
        }
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java) ?: return false
        return dpm.isAdminActive(FocusDeviceAdminReceiver.componentName(context))
    }

    fun notifyProtectionDisabled(
        context: Context,
        missingAccessibility: Boolean,
        missingDeviceAdmin: Boolean,
    ) {
        if (!missingAccessibility && !missingDeviceAdmin) return
        val manager = ensureChannel(context)

        val missingDesc = when {
            missingAccessibility && missingDeviceAdmin -> "Accessibility Service and Device Admin are disabled"
            missingAccessibility -> "Accessibility Service was turned off"
            else -> "Device Admin Uninstall Guard was deactivated"
        }

        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                ALERT_NOTIFICATION_ID,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        val body = "$missingDesc while Sentinel protection is active. Tap to restore your shield immediately."
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sentinel_notification)
            .setContentTitle("Urgent: Sentinel Disabled")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching { manager.notify(ALERT_NOTIFICATION_ID, notification) }
    }

    fun cancelProtectionAlert(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.cancel(ALERT_NOTIFICATION_ID) }
    }

    /**
     * Prompts the user to resume the local DNS VPN when Android 15+ blocks starting a specialUse
     * foreground service directly from BOOT_COMPLETED. Tapping the notification opens Sentinel
     * with foreground-service launch eligibility.
     */
    fun notifyVpnResumeRequired(context: Context) {
        val manager = ensureChannel(context)
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                context,
                VPN_RESUME_NOTIFICATION_ID,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val body = "Tap to turn Sentinel's extra website blocker back on after restart, or turn on Always-on VPN in Android Settings."
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sentinel_notification)
            .setContentTitle("Turn Sentinel blocker back on")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching { manager.notify(VPN_RESUME_NOTIFICATION_ID, notification) }
    }

    fun cancelVpnResumeAlert(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.cancel(VPN_RESUME_NOTIFICATION_ID) }
    }

    private fun ensureChannel(context: Context): NotificationManager {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Sentinel Protection Alerts",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Urgent alerts when Accessibility Service or Device Admin is disabled."
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
        return manager
    }
}
