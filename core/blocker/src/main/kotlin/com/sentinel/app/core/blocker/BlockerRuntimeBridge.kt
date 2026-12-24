package com.sentinel.app.core.blocker

import android.content.Context
import android.net.Network
import com.sentinel.app.core.data.model.FocusShieldSettings
import com.sentinel.app.core.data.repository.BlocklistRepository
import com.sentinel.app.core.data.repository.RewireRepository
import com.sentinel.app.core.data.repository.SettingsRepository
import com.sentinel.app.core.data.rewire.RewireDecision
import com.sentinel.app.core.data.rewire.RewireSchedule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicReference

object BlockerRuntimeBridge {
    @Volatile
    var blocklistRepository: BlocklistRepository? = null

    @Volatile
    var settingsRepository: SettingsRepository? = null

    @Volatile
    var rewireRepository: RewireRepository? = null

    @Volatile
    var overlayLauncher: (
        (context: Context, blockedTarget: String, reason: String, blockedBrowserPkg: String?) -> Unit
    )? = null

    @Volatile
    var rewireGateLauncher: (
        (context: Context, packageName: String, displayName: String, decision: RewireDecision) -> Unit
    )? = null

    /** Latest persisted settings snapshot cached by AppContainer for zero-flicker / fast reads. */
    val latestSettings: AtomicReference<FocusShieldSettings?> = AtomicReference(null)

    /** Latest enabled Rewire schedules cached by AppContainer for zero-IO hot-path evaluation. */
    val latestRewireSchedules: AtomicReference<List<RewireSchedule>> = AtomicReference(emptyList())

    /** Active non-VPN physical network tracked by FocusVpnService (used by PrivateDnsDetector). */
    val activePhysicalNetwork: AtomicReference<Network?> = AtomicReference(null)

    /** Cached Device Admin active state updated by FocusDeviceAdminReceiver to avoid hot-path IPC. */
    @Volatile
    var cachedDeviceAdminActive: Boolean? = null

    /** Returns true when Device Admin deactivation must be guarded (Strict Lock ON and outside 5-min unlock). */
    @Volatile
    var isDeviceAdminLocked: () -> Boolean = {
        latestSettings.get()?.isStrictAntiTamperEnforced() == true
    }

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
