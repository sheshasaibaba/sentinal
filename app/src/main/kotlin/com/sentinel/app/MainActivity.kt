package com.sentinel.app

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import com.sentinel.app.core.blocker.admin.FocusDeviceAdminReceiver
import com.sentinel.app.core.blocker.dns.PrivateDnsDetector
import com.sentinel.app.core.blocker.usage.DailyUsageTracker
import com.sentinel.app.core.blocker.vpn.FocusVpnService
import com.sentinel.app.core.blocker.watchdog.WatchdogNotifier
import com.sentinel.app.navigation.FocusShieldNavHost
import com.sentinel.app.ui.shield.ShieldViewModel
import com.sentinel.app.ui.theme.FocusShieldTheme
import com.sentinel.app.ui.theme.resolveIsDarkTheme
import com.sentinel.app.util.PermissionStatusChecker
import com.sentinel.app.util.SystemPermissionsStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val appContainer by lazy { (application as BlockerApplication).container }

    private val shieldViewModel: ShieldViewModel by viewModels {
        ShieldViewModel.Factory(
            settingsRepository = appContainer.settingsRepository,
            blocklistRepository = appContainer.blocklistRepository,
            rewireRepository = appContainer.rewireRepository,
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
            val shieldUiState by shieldViewModel.uiState.collectAsStateWithLifecycle()
            val themeMode = shieldUiState.settings.themeMode
            val isDark = resolveIsDarkTheme(themeMode)
            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }
            FocusShieldTheme(themeMode = themeMode) {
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
        lifecycleScope.launch(Dispatchers.IO) {
            val hasUsageAccess = PermissionStatusChecker.hasUsageAccess(applicationContext)
            val hasAccessibility = PermissionStatusChecker.hasAccessibilityEnabled(applicationContext)
            val hasDeviceAdmin = PermissionStatusChecker.hasDeviceAdmin(applicationContext)
            val isDeviceOwner = PermissionStatusChecker.isDeviceOwner(applicationContext)
            val privateDns = PrivateDnsDetector.inspect(applicationContext)
            FocusDeviceAdminReceiver.logSecurityState(applicationContext, "MainActivity.onResume")

            if (hasAccessibility && hasDeviceAdmin) {
                WatchdogNotifier.cancelProtectionAlert(applicationContext)
            }

            shieldViewModel.refreshPermissions(
                SystemPermissionsStatus(
                    usageAccessGranted = hasUsageAccess,
                    accessibilityGranted = hasAccessibility,
                    vpnRunning = BlockerRuntimeBridge.vpnRunning.value,
                    deviceAdminGranted = hasDeviceAdmin,
                    isDeviceOwner = isDeviceOwner,
                    privateDnsBypassActive = privateDns.bypassesLocalDnsVpn,
                    privateDnsServerHost = privateDns.serverHost,
                ),
            )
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
