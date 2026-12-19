package com.androidblocker.serious.core.blocker

import android.content.Context
import com.androidblocker.serious.core.data.repository.BlocklistRepository
import com.androidblocker.serious.core.data.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object BlockerRuntimeBridge {
    @Volatile
    var blocklistRepository: BlocklistRepository? = null

    @Volatile
    var settingsRepository: SettingsRepository? = null

    @Volatile
    var overlayLauncher: (
        (context: Context, blockedTarget: String, reason: String, blockedBrowserPkg: String?) -> Unit
    )? = null

    private val _vpnRunning = MutableStateFlow(false)
    val vpnRunning: StateFlow<Boolean> = _vpnRunning.asStateFlow()

    private val _accessibilityRunning = MutableStateFlow(false)
    val accessibilityRunning: StateFlow<Boolean> = _accessibilityRunning.asStateFlow()

    fun setVpnRunning(running: Boolean) {
        _vpnRunning.value = running
    }

    fun setAccessibilityRunning(running: Boolean) {
        _accessibilityRunning.value = running
    }
}
