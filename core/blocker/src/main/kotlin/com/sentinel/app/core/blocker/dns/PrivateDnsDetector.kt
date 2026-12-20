package com.sentinel.app.core.blocker.dns

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.provider.Settings
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import java.util.Locale

enum class PrivateDnsMode {
    OFF,
    OPPORTUNISTIC,
    STRICT_HOSTNAME,
}

data class PrivateDnsStatus(
    val mode: PrivateDnsMode = PrivateDnsMode.OFF,
    val serverHost: String? = null,
    /** True when encrypted Private DNS (DoT/DoH) is active and may bypass local UDP-53 filtering. */
    val bypassesLocalDnsVpn: Boolean = false,
)

/**
 * Inspects Android Private DNS (DNS-over-TLS / DoH) settings and underlying LinkProperties so
 * Sentinel can warn the user when encrypted DNS may bypass the local UDP-53 VPN sinkhole.
 */
object PrivateDnsDetector {

    fun inspect(
        context: Context,
        physicalNetwork: Network? = BlockerRuntimeBridge.activePhysicalNetwork.get(),
    ): PrivateDnsStatus {
        val modeRaw = runCatching {
            Settings.Global.getString(context.contentResolver, "private_dns_mode")
        }.getOrNull()
        val specifierRaw = runCatching {
            Settings.Global.getString(context.contentResolver, "private_dns_specifier")
        }.getOrNull()

        var linkActive = false
        var linkServer: String? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching {
                val cm = context.getSystemService(ConnectivityManager::class.java)
                val targetNet = physicalNetwork ?: cm?.activeNetwork
                val lp = cm?.getLinkProperties(targetNet)
                if (lp != null) {
                    linkActive = lp.isPrivateDnsActive
                    linkServer = lp.privateDnsServerName
                }
            }
        }

        return evaluateMode(
            modeRaw = modeRaw,
            specifierRaw = specifierRaw,
            linkPrivateDnsActive = linkActive,
            linkServerName = linkServer,
        )
    }

    /** Pure, unit-testable classification of Android's Private DNS state. */
    fun evaluateMode(
        modeRaw: String?,
        specifierRaw: String?,
        linkPrivateDnsActive: Boolean = false,
        linkServerName: String? = null,
    ): PrivateDnsStatus {
        val normalized = modeRaw?.trim()?.lowercase(Locale.ROOT)
        val host = specifierRaw?.trim()?.takeIf { it.isNotEmpty() }
            ?: linkServerName?.trim()?.takeIf { it.isNotEmpty() }

        return when (normalized) {
            "hostname" -> PrivateDnsStatus(
                mode = PrivateDnsMode.STRICT_HOSTNAME,
                serverHost = host,
                bypassesLocalDnsVpn = true,
            )
            "opportunistic" -> PrivateDnsStatus(
                mode = PrivateDnsMode.OPPORTUNISTIC,
                serverHost = host,
                bypassesLocalDnsVpn = linkPrivateDnsActive,
            )
            "off" -> PrivateDnsStatus(
                mode = PrivateDnsMode.OFF,
                serverHost = null,
                bypassesLocalDnsVpn = false,
            )
            else -> PrivateDnsStatus(
                mode = if (linkPrivateDnsActive) PrivateDnsMode.OPPORTUNISTIC else PrivateDnsMode.OFF,
                serverHost = if (linkPrivateDnsActive) host else null,
                bypassesLocalDnsVpn = linkPrivateDnsActive,
            )
        }
    }
}
