package com.androidblocker.serious.core.blocker.accessibility

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

data class DetectedBrowserInfo(
    val packageName: String,
    val appName: String,
    val isBuiltInSupported: Boolean,
)

/**
 * Discovers installed web browsers via Android's standard BROWSABLE https intent query.
 * Works across Chrome, Brave, Firefox, Edge, Opera, DuckDuckGo, Samsung Internet, Vivaldi,
 * Kiwi, Via, Tor, Mull, and any third-party browser installed on the device.
 */
object InstalledBrowserDetector {

    fun detectInstalledBrowsers(context: Context): List<DetectedBrowserInfo> {
        val pm = context.packageManager
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    probe,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probe, PackageManager.MATCH_ALL)
            }
        }.getOrDefault(emptyList())

        val seen = LinkedHashSet<String>()
        val result = ArrayList<DetectedBrowserInfo>(resolved.size)
        for (info in resolved) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == context.packageName || !seen.add(pkg)) continue
            val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: pkg
            result += DetectedBrowserInfo(
                packageName = pkg,
                appName = label,
                isBuiltInSupported = ScreenGuardEvaluator.isBrowserLike(pkg),
            )
        }
        return result.sortedWith(
            compareByDescending<DetectedBrowserInfo> { it.isBuiltInSupported }
                .thenBy { it.appName.lowercase() },
        )
    }

    fun detectInstalledBrowserPackages(context: Context): Set<String> =
        detectInstalledBrowsers(context).mapTo(LinkedHashSet()) { it.packageName }
}
