package com.androidblocker.serious

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.androidblocker.serious.core.blocker.BlockerRuntimeBridge
import com.androidblocker.serious.core.blocker.admin.FocusDeviceAdminReceiver
import com.androidblocker.serious.core.blocker.dns.PrivateDnsDetector
import com.androidblocker.serious.core.blocker.usage.DailyUsageTracker
import com.androidblocker.serious.core.blocker.vpn.FocusVpnService
import com.androidblocker.serious.core.blocker.watchdog.WatchdogNotifier
import com.androidblocker.serious.navigation.FocusShieldNavHost
import com.androidblocker.serious.ui.shield.ShieldViewModel
import com.androidblocker.serious.ui.theme.FocusShieldTheme
import com.androidblocker.serious.util.PermissionStatusChecker
import com.androidblocker.serious.util.SystemPermissionsStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { (application as BlockerApplication).container }

    private val shieldViewModel: ShieldViewModel by viewModels {
        ShieldViewModel.Factory(
            settingsRepository = appContainer.settingsRepository,
            blocklistRepository = appContainer.blocklistRepository,
            vpnRunningFlow = BlockerRuntimeBridge.vpnRunning,
            accessibilityRunningFlow = BlockerRuntimeBridge.accessibilityRunning,
        )
    }

    private val vpnConsentLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            startLocalVpn()
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        requestVpnConsentAndStart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        setContent {
            FocusShieldTheme {
                FocusShieldNavHost(
                    container = appContainer,
                    shieldViewModel = shieldViewModel,
                    onOpenUsageAccessSettings = ::openUsageAccessSettings,
                    onOpenAccessibilitySettings = ::openAccessibilitySettings,
                    onToggleVpn = ::handleVpnToggle,
                    onOpenDeviceAdminSettings = ::openDeviceAdminPrompt,
                    onOpenNetworkDnsSettings = ::openNetworkDnsSettings,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val hasUsageAccess = PermissionStatusChecker.hasUsageAccess(this)
        val hasAccessibility = PermissionStatusChecker.hasAccessibilityEnabled(this)
        val hasDeviceAdmin = PermissionStatusChecker.hasDeviceAdmin(this)
        val privateDns = PrivateDnsDetector.inspect(this)

        if (hasAccessibility && hasDeviceAdmin) {
            WatchdogNotifier.cancelProtectionAlert(this)
        }

        shieldViewModel.refreshPermissions(
            SystemPermissionsStatus(
                usageAccessGranted = hasUsageAccess,
                accessibilityGranted = hasAccessibility,
                vpnRunning = BlockerRuntimeBridge.vpnRunning.value,
                deviceAdminGranted = hasDeviceAdmin,
                privateDnsBypassActive = privateDns.bypassesLocalDnsVpn,
                privateDnsServerHost = privateDns.serverHost,
            ),
        )
        lifecycleScope.launch(Dispatchers.IO) {
            appContainer.settingsRepository.checkpointRecoveryTimer()
            if (hasUsageAccess) {
                val usage = DailyUsageTracker.queryTodayUsageMinutes(applicationContext)
                appContainer.blocklistRepository.syncDailyAppUsage(usage)
            }
        }
    }

    private fun handleVpnToggle(enable: Boolean) {
        if (!enable) {
            shieldViewModel.setVpnEnabledPref(false)
            FocusVpnService.stop(this)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestVpnConsentAndStart()
        }
    }

    private fun requestVpnConsentAndStart() {
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnConsentLauncher.launch(prepareIntent)
        } else {
            startLocalVpn()
        }
    }

    private fun startLocalVpn() {
        shieldViewModel.setVpnEnabledPref(true)
        FocusVpnService.start(this)
    }

    private fun openUsageAccessSettings() {
        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openDeviceAdminPrompt() {
        val component = FocusDeviceAdminReceiver.componentName(this)
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Prevents impulsive uninstallation of Sentinel while Strict Anti-Tamper Lock is enabled.",
            )
        }
        startActivity(intent)
    }

    private fun openNetworkDnsSettings() {
        val opened = runCatching {
            startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }.isSuccess
        if (!opened) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }
}
