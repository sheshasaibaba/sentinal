package com.sentinel.app.core.blocker.vpn

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.sentinel.app.core.blocker.BlockerRuntimeBridge
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class NetworkCandidate<N>(
    val network: N,
    val hasInternet: Boolean,
    val isVpn: Boolean,
    val isValidated: Boolean,
    val dnsServers: List<InetAddress>,
    /** Tie-breaker only when capabilities and active-network preference match: Ethernet=3, Wi-Fi=2, Cellular=1, Other=0. */
    val transportPriority: Int = 0,
    val isNotMetered: Boolean = false,
    val isCaptivePortal: Boolean = false,
    val isNotSuspended: Boolean = true,
)

data class UpstreamSnapshot<N>(
    val network: N?,
    val orderedDnsServers: List<InetAddress>,
    val generation: Long,
)

/**
 * Pure Kotlin, thread-safe, JVM-testable selection engine for choosing the best non-VPN physical
 * network and filtering valid upstream DNS servers (IPv4 preferred, global IPv6 supported for
 * IPv6-only NAT64/DNS64 carriers).
 */
class UpstreamNetworkSelector<N>(
    private val excludedDnsHost: String = "198.18.0.2",
    private val onSelectionChanged: (UpstreamSnapshot<N>) -> Unit = {},
) {
    private val lock = Any()
    private val candidates = LinkedHashMap<N, NetworkCandidate<N>>()
    private val generationCounter = AtomicLong(0L)
    private val snapshotRef = AtomicReference(
        UpstreamSnapshot<N>(network = null, orderedDnsServers = emptyList(), generation = 0L),
    )

    fun currentSnapshot(): UpstreamSnapshot<N> = snapshotRef.get()

    fun upsertCandidate(candidate: NetworkCandidate<N>, activeNonVpnNetwork: N? = null): UpstreamSnapshot<N> {
        val (snapshot, changed) = synchronized(lock) {
            candidates[candidate.network] = candidate
            recomputeLocked(activeNonVpnNetwork)
        }
        if (changed) onSelectionChanged(snapshot)
        return snapshot
    }

    fun removeCandidate(network: N, activeNonVpnNetwork: N? = null): UpstreamSnapshot<N> {
        val (snapshot, changed) = synchronized(lock) {
            candidates.remove(network)
            recomputeLocked(activeNonVpnNetwork)
        }
        if (changed) onSelectionChanged(snapshot)
        return snapshot
    }

    fun clear(): UpstreamSnapshot<N> {
        val (snapshot, changed) = synchronized(lock) {
            candidates.clear()
            recomputeLocked(null)
        }
        if (changed) onSelectionChanged(snapshot)
        return snapshot
    }

    fun recompute(activeNonVpnNetwork: N?): UpstreamSnapshot<N> {
        val (snapshot, changed) = synchronized(lock) {
            recomputeLocked(activeNonVpnNetwork)
        }
        if (changed) onSelectionChanged(snapshot)
        return snapshot
    }

    private fun recomputeLocked(activeNonVpnNetwork: N?): Pair<UpstreamSnapshot<N>, Boolean> {
        val eligible = candidates.values.filter { it.hasInternet && !it.isVpn }
        val selected = eligible.maxWithOrNull(
            compareBy<NetworkCandidate<N>>(
                { it.isValidated && !it.isCaptivePortal && it.isNotSuspended },
                { it.isValidated },
                { !it.isCaptivePortal },
                { it.isNotSuspended },
                { activeNonVpnNetwork != null && it.network == activeNonVpnNetwork },
                { filterValidDns(it.dnsServers, excludedDnsHost).isNotEmpty() },
                { it.isNotMetered },
                { it.transportPriority },
            ),
        )

        val filteredDns = selected?.let { filterValidDns(it.dnsServers, excludedDnsHost) }.orEmpty()
        val prev = snapshotRef.get()
        val changed = prev.network != selected?.network || prev.orderedDnsServers != filteredDns

        return if (changed) {
            val next = UpstreamSnapshot(
                network = selected?.network,
                orderedDnsServers = filteredDns,
                generation = generationCounter.incrementAndGet(),
            )
            snapshotRef.set(next)
            next to true
        } else {
            prev to false
        }
    }

    companion object {
        const val PRIORITY_ETHERNET = 3
        const val PRIORITY_WIFI = 2
        const val PRIORITY_CELLULAR = 1
        const val PRIORITY_OTHER = 0

        /**
         * Returns valid upstream DNS servers, ordering IPv4 before global IPv6 so dual-stack
         * networks use IPv4 first while IPv6-only (NAT64/DNS64) networks still resolve cleanly.
         */
        fun filterValidDns(
            rawServers: List<InetAddress>,
            excludedHost: String = "198.18.0.2",
        ): List<InetAddress> {
            val ipv4 = LinkedHashSet<InetAddress>()
            val ipv6 = LinkedHashSet<InetAddress>()
            for (addr in rawServers) {
                if (addr.isLoopbackAddress || addr.isLinkLocalAddress ||
                    addr.isAnyLocalAddress || addr.isMulticastAddress
                ) {
                    continue
                }
                if (addr.hostAddress == excludedHost) continue
                when (addr) {
                    is Inet4Address -> ipv4.add(addr)
                    is Inet6Address -> ipv6.add(addr)
                }
            }
            return buildList(ipv4.size + ipv6.size) {
                addAll(ipv4)
                addAll(ipv6)
            }
        }

        fun filterValidIpv4Dns(
            rawServers: List<InetAddress>,
            excludedHost: String = "198.18.0.2",
        ): List<InetAddress> = filterValidDns(rawServers, excludedHost).filterIsInstance<Inet4Address>()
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
    private val excludedDnsHost: String = "198.18.0.2",
    private val onCacheInvalidate: () -> Unit,
) {
    private val registered = AtomicBoolean(false)
    private val defaultProbeRegistered = AtomicBoolean(false)

    private val selector = UpstreamNetworkSelector<Network>(
        excludedDnsHost = excludedDnsHost,
        onSelectionChanged = { snapshot ->
            BlockerRuntimeBridge.activePhysicalNetwork.set(snapshot.network)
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

    fun start(initialPhysicalNetwork: Network? = null) {
        if (!registered.compareAndSet(false, true)) return

        // Seed immediately from the pre-VPN active network (captured before builder.establish())
        // so the very first DNS queries succeed without waiting for onAvailable().
        val seedNetwork = initialPhysicalNetwork ?: activeNonVpnNetwork()
        seedNetwork?.let { refreshNetwork(it, explicitActiveNetwork = seedNetwork) }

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
            (initialPhysicalNetwork ?: activeNonVpnNetwork())?.let {
                refreshNetwork(it, explicitActiveNetwork = it)
            }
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
        BlockerRuntimeBridge.activePhysicalNetwork.set(null)
        selector.clear()
    }

    private fun refreshNetwork(
        network: Network,
        caps: NetworkCapabilities? = null,
        lp: LinkProperties? = null,
        explicitActiveNetwork: Network? = null,
    ) {
        val resolvedCaps = caps ?: runCatching { connectivityManager.getNetworkCapabilities(network) }.getOrNull()
            ?: return
        val resolvedLp = lp ?: runCatching { connectivityManager.getLinkProperties(network) }.getOrNull()
        val transportPriority = when {
            resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> UpstreamNetworkSelector.PRIORITY_ETHERNET
            resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> UpstreamNetworkSelector.PRIORITY_WIFI
            resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> UpstreamNetworkSelector.PRIORITY_CELLULAR
            else -> UpstreamNetworkSelector.PRIORITY_OTHER
        }
        val isNotSuspended = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
        } else {
            true
        }
        val candidate = NetworkCandidate(
            network = network,
            hasInternet = resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
            isVpn = resolvedCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
            isValidated = resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            dnsServers = resolvedLp?.dnsServers.orEmpty(),
            transportPriority = transportPriority,
            isNotMetered = resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
            isCaptivePortal = resolvedCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
            isNotSuspended = isNotSuspended,
        )
        selector.upsertCandidate(candidate, explicitActiveNetwork ?: activeNonVpnNetwork())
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
