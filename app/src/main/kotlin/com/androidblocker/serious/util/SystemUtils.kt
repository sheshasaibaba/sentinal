package com.androidblocker.serious.util

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.core.app.NotificationCompat
import com.androidblocker.serious.core.blocker.R as BlockerR
import com.androidblocker.serious.core.blocker.accessibility.BlockerAccessibilityService
import com.androidblocker.serious.core.blocker.admin.FocusDeviceAdminReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val icon: ImageBitmap?,
)

class InstalledAppsProvider(private val context: Context) {
    @Volatile
    private var cachedApps: List<InstalledAppInfo>? = null
    private val iconCache = LruCache<String, ImageBitmap>(64)

    suspend fun loadLaunchableApps(): List<InstalledAppInfo> {
        cachedApps?.let { return it }
        return withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val activities = pm.queryIntentActivities(launcherIntent, 0)
            val seen = HashSet<String>()
            val result = ArrayList<InstalledAppInfo>(activities.size)

            for (resolveInfo in activities) {
                val pkg = resolveInfo.activityInfo?.packageName ?: continue
                if (pkg == context.packageName || !seen.add(pkg)) continue
                val label = resolveInfo.loadLabel(pm).toString().takeIf { it.isNotBlank() } ?: pkg
                val iconBitmap = iconCache.get(pkg) ?: runCatching {
                    drawableToBitmap(resolveInfo.loadIcon(pm), 96).asImageBitmap()
                }.getOrNull()?.also { iconCache.put(pkg, it) }
                result.add(InstalledAppInfo(packageName = pkg, appName = label, icon = iconBitmap))
            }

            result.sortBy { it.appName.lowercase() }
            cachedApps = result
            result
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, sizePx, sizePx, true)
        }
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}

@Immutable
data class SystemPermissionsStatus(
    val usageAccessGranted: Boolean = false,
    val accessibilityGranted: Boolean = false,
    val vpnRunning: Boolean = false,
    val deviceAdminGranted: Boolean = false,
    val privateDnsBypassActive: Boolean = false,
    val privateDnsServerHost: String? = null,
)

object PermissionStatusChecker {
    fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasAccessibilityEnabled(context: Context): Boolean {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        val expected = "${context.packageName}/${BlockerAccessibilityService::class.java.name}"
        return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun hasDeviceAdmin(context: Context): Boolean {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        return dpm.isAdminActive(FocusDeviceAdminReceiver.componentName(context))
    }
}

object MotivationNotifier {
    private const val CHANNEL_ID = "focusshield_motivation_channel"
    private const val NOTIFICATION_ID = 2005
    private const val BRIEFING_NOTIFICATION_ID = 2006

    fun sendPurposeReminder(context: Context, motivationNote: String) {
        val manager = ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(BlockerR.drawable.ic_sentinel_notification)
            .setContentTitle("Stay Strong — Remember Your Purpose")
            .setContentText(motivationNote)
            .setStyle(NotificationCompat.BigTextStyle().bigText(motivationNote))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun sendOnboardingBriefing(context: Context) {
        val manager = ensureChannel(context)
        val summary = "Next time you unlock Sentinel: 1) Password • 2) 3×3 Pattern • 3) Captcha • 4) Focus Game • 5) Purpose Note (30s) • 6) Sliding Puzzle • 7) Strategy Game • 8) Liquid Charge + Phrase."
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(BlockerR.drawable.ic_sentinel_notification)
            .setContentTitle("Sentinel Ready — 8-Layer Unlock")
            .setContentText("Your 8-layer shield is ready whenever you activate Strict Lock.")
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        runCatching { manager.notify(BRIEFING_NOTIFICATION_ID, notification) }
    }

    private fun ensureChannel(context: Context): NotificationManager {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Sentinel Motivation & Briefing",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Reminds you of your purpose and 7-step unlock commitment."
        }
        manager.createNotificationChannel(channel)
        return manager
    }
}

/**
 * Disables the Compose copy/paste floating toolbar on sensitive Gauntlet text inputs.
 */
object DisabledTextToolbar : TextToolbar {
    override val status: TextToolbarStatus = TextToolbarStatus.Hidden
    override fun hide() {}
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {}
}

/** Clears the primary clip so a password copied beforehand cannot be pasted into the gauntlet. */
object ClipboardGuard {
    fun clear(context: Context) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip()
            } else {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
            }
        }
    }
}

tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
