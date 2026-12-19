package com.androidblocker.serious.core.blocker.vpn

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class NetworkCandidate<N>(
    val network: N,
    val hasInternet: Boolean,
    val isVpn: Boolean,
    val isValidated: Boolean,
    val dnsServers: List<InetAddress>,
)

data class UpstreamSnapshot<N>(
    val network: N?,
    val orderedDnsServers: List<InetAddress>,
    val generation: Long,
)

/**
 * Pure Kotlin, JVM-testable selection engine for choosing the best non-VPN physical
 * network and filtering valid IPv4 upstream DNS servers.
 */
class UpstreamNetworkSelector<N>(
    private val excludedDnsHost: String = "10.0.0.2",
    private val onSelectionChanged: (UpstreamSnapshot<N>) -> Unit = {},
) {
    private val candidates = ConcurrentHashMap<N, NetworkCandidate<N>>()
    private val generationCounter = AtomicLong(0L)
    private val snapshotRef = AtomicReference(
        UpstreamSnapshot<N>(network = null, orderedDnsServers = emptyList(), generation = 0L),
    )

    fun currentSnapshot(): UpstreamSnapshot<N> = snapshotRef.get()

    fun upsertCandidate(candidate: NetworkCandidate<N>, activeNonVpnNetwork: N? = null): UpstreamSnapshot<N> {
        candidates[candidate.network] = candidate
        return recompute(activeNonVpnNetwork)
    }

    fun removeCandidate(network: N, activeNonVpnNetwork: N? = null): UpstreamSnapshot<N> {
        candidates.remove(network)
        return recompute(activeNonVpnNetwork)
    }

    fun clear(): UpstreamSnapshot<N> {
        candidates.clear()
        return recompute(null)
    }

    fun recompute(activeNonVpnNetwork: N?): UpstreamSnapshot<N> {
        val eligible = candidates.values.filter { it.hasInternet && !it.isVpn }
        val selected = eligible.firstOrNull { it.isValidated && it.network == activeNonVpnNetwork }
            ?: eligible.firstOrNull { it.isValidated }
            ?: eligible.firstOrNull { it.network == activeNonVpnNetwork }
            ?: eligible.firstOrNull()

        val filteredDns = selected?.let { filterValidIpv4Dns(it.dnsServers, excludedDnsHost) }.orEmpty()
        val prev = snapshotRef.get()
        val changed = prev.network != selected?.network || prev.orderedDnsServers != filteredDns

        return if (changed) {
            val next = UpstreamSnapshot(
                network = selected?.network,
                orderedDnsServers = filteredDns,
                generation = generationCounter.incrementAndGet(),
            )
            snapshotRef.set(next)
            onSelectionChanged(next)
            next
        } else {
            prev
        }
    }

    companion object {
        fun filterValidIpv4Dns(
            rawServers: List<InetAddress>,
            excludedHost: String = "10.0.0.2",
        ): List<InetAddress> {
            val result = LinkedHashSet<InetAddress>()
            for (addr in rawServers) {
                if (addr !is Inet4Address) continue
                if (addr.isLoopbackAddress || addr.isLinkLocalAddress ||
                    addr.isAnyLocalAddress || addr.isMulticastAddress
                ) {
                    continue
                }
                if (addr.hostAddress == excludedHost) continue
                result.add(addr)
            }
            return result.toList()
        }
    }
}

/**
 * Thin Android ConnectivityManager adapter around [UpstreamNetworkSelector].
 * Uses registerNetworkCallback(INTERNET + NOT_VPN) and updates VpnService.setUnderlyingNetworks.
 */
class AndroidUnderlyingNetworkTracker(
    private val connectivityManager: ConnectivityManager,
    private val applyUnderlyingNetworks: (Array<Network>?) -> Unit,
    private val diagnostics: VpnDiagnostics,
    private val isDebuggable: Boolean,
    private val excludedDnsHost: String = "10.0.0.2",
    private val onCacheInvalidate: () -> Unit,
) {
    private val registered = AtomicBoolean(false)
    private val defaultProbeRegistered = AtomicBoolean(false)

    private val selector = UpstreamNetworkSelector<Network>(
        excludedDnsHost = excludedDnsHost,
        onSelectionChanged = { snapshot ->
            diagnostics.networkChanges.incrementAndGet()
            onCacheInvalidate()
            applyUnderlyingSafely(snapshot.network)
        },
    )

    private val physicalCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            refreshNetwork(network)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            refreshNetwork(network, caps = caps)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            refreshNetwork(network, lp = linkProperties)
        }

        override fun onLost(network: Network) {
            selector.removeCandidate(network, activeNonVpnNetwork())
        }
    }

    // Debug-only probe to observe whether registerDefaultNetworkCallback reports the VPN network.
    private val debugDefaultProbe = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                diagnostics.defaultCallbackReturnedVpn.incrementAndGet()
            }
        }
    }

    fun currentSnapshot(): UpstreamSnapshot<Network> = selector.currentSnapshot()

    fun start() {
        if (!registered.compareAndSet(false, true)) return

        // Seed immediately from active non-VPN network if available so first queries don't wait
        activeNonVpnNetwork()?.let { refreshNetwork(it) }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        val ok = runCatching {
            connectivityManager.registerNetworkCallback(request, physicalCallback)
        }.isSuccess

        if (!ok) {
            registered.set(false)
            diagnostics.callbackFallbacks.incrementAndGet()
            activeNonVpnNetwork()?.let { refreshNetwork(it) }
        }

        if (isDebuggable && defaultProbeRegistered.compareAndSet(false, true)) {
            val probeOk = runCatching {
                connectivityManager.registerDefaultNetworkCallback(debugDefaultProbe)
            }.isSuccess
            if (!probeOk) defaultProbeRegistered.set(false)
        }

        // Apply initial underlying network right after VPN establish()
        applyUnderlyingSafely(selector.currentSnapshot().network)
    }

    fun stop() {
        if (registered.compareAndSet(true, false)) {
            runCatching { connectivityManager.unregisterNetworkCallback(physicalCallback) }
        }
        if (defaultProbeRegistered.compareAndSet(true, false)) {
            runCatching { connectivityManager.unregisterNetworkCallback(debugDefaultProbe) }
        }
        selector.clear()
    }

    private fun refreshNetwork(
        network: Network,
        caps: NetworkCapabilities? = null,
        lp: LinkProperties? = null,
    ) {
        val resolvedCaps = caps ?: runCatching { connectivityManager.getNetworkCapabilities(network) }.getOrNull()
            ?: return
        val resolvedLp = lp ?: runCatching { connectivityManager.getLinkProperties(network) }.getOrNull()
        val candidate = NetworkCandidate(
            network = network,
            hasInternet = resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            isVpn = resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
            isValidated = resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            dnsServers = resolvedLp?.dnsServers.orEmpty(),
        )
        selector.upsertCandidate(candidate, activeNonVpnNetwork())
    }

    private fun activeNonVpnNetwork(): Network? {
        val active = runCatching { connectivityManager.activeNetwork }.getOrNull() ?: return null
        val caps = runCatching { connectivityManager.getNetworkCapabilities(active) }.getOrNull() ?: return null
        return if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) null else active
    }

    private fun applyUnderlyingSafely(network: Network?) {
        // Using emptyArray() when no physical network exists explicitly signals "no underlying network"
        // without falling back to system default (which null would do).
        try {
            applyUnderlyingNetworks(if (network != null) arrayOf(network) else emptyArray())
        } catch (_: SecurityException) {
            diagnostics.setUnderlyingErrors.incrementAndGet()
        } catch (_: IllegalStateException) {
            diagnostics.setUnderlyingErrors.incrementAndGet()
        } catch (_: IllegalArgumentException) {
            diagnostics.setUnderlyingErrors.incrementAndGet()
        }
    }
}
