package com.sentinel.app.core.blocker.dns

import android.net.Network
import com.sentinel.app.core.blocker.vpn.UpstreamSnapshot
import com.sentinel.app.core.blocker.vpn.VpnDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Single source of truth for starting DNS/VPN tuning constants (to be tuned from device baselines).
 */
data class DnsTuning(
    val perUpstreamTimeoutMs: Long = 1500L,
    val totalQueryDeadlineMs: Long = 3000L,
    val maxConcurrentForwards: Int = 32,
    val maxQueueWaitMs: Long = 500L,
    val cacheMaxEntries: Int = 256,
    val ttlMinSeconds: Int = 10,
    val ttlMaxSeconds: Int = DnsResponseCache.MAX_SERVED_LIFETIME_SEC,
    val negativeTtlSeconds: Int = 30,
    val tcpConnectTimeoutMs: Int = 1000,
    val tcpReadTimeoutMs: Int = 1500,
    val maxServerAttempts: Int = 2,
    val upstreamUdpBufferSize: Int = 4096,
) {
    companion object {
        val FALLBACK_DNS_SERVERS: List<InetAddress> = listOf(
            InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1)),
            InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8)),
        )

        val FALLBACK_IPV6_DNS_SERVERS: List<InetAddress> = listOf(
            // 2606:4700:4700::1111 (Cloudflare)
            InetAddress.getByAddress(
                byteArrayOf(
                    0x26, 0x06, 0x47, 0x00, 0x47, 0x00, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x11, 0x11,
                ),
            ),
            // 2001:4860:4860::8888 (Google)
            InetAddress.getByAddress(
                byteArrayOf(
                    0x20, 0x01, 0x48, 0x60, 0x48, 0x60, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x88.toByte(), 0x88.toByte(),
                ),
            ),
        )
    }
}

/**
 * Transport abstraction so [DnsUpstreamForwarder] can be tested deterministically on the JVM.
 */
interface DnsUpstreamTransport<N> {
    suspend fun sendUdp(
        network: N,
        server: InetAddress,
        payload: ByteArray,
        timeoutMs: Int,
        maxReceiveBytes: Int,
    ): ByteArray?

    suspend fun sendTcp(
        network: N,
        server: InetAddress,
        payload: ByteArray,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): ByteArray?
}

/**
 * Production Android transport using protected + network-bound sockets with cancellation cleanup.
 */
class AndroidSocketDnsTransport(
    private val protectDatagramSocket: (DatagramSocket) -> Boolean,
    private val protectStreamSocket: (Socket) -> Boolean,
) : DnsUpstreamTransport<Network> {

    override suspend fun sendUdp(
        network: Network,
        server: InetAddress,
        payload: ByteArray,
        timeoutMs: Int,
        maxReceiveBytes: Int,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val socket = DatagramSocket()
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) runCatching { socket.close() }
        }
        try {
            socket.use { s ->
                if (!protectDatagramSocket(s)) return@withContext null
                try {
                    network.bindSocket(s)
                } catch (_: IOException) {
                    return@withContext null
                }
                s.soTimeout = timeoutMs.coerceAtLeast(100)
                // Connect UDP socket so kernel filters spoofed sources and surfaces ICMP errors immediately.
                s.connect(server, DnsPacketParser.DNS_PORT)
                val outPacket = DatagramPacket(payload, payload.size)
                s.send(outPacket)

                val buf = ByteArray(maxReceiveBytes)
                val inPacket = DatagramPacket(buf, buf.size)
                s.receive(inPacket)
                buf.copyOf(inPacket.length)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            cancelHandle.dispose()
        }
    }

    override suspend fun sendTcp(
        network: Network,
        server: InetAddress,
        payload: ByteArray,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val socket = Socket()
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) runCatching { socket.close() }
        }
        try {
            socket.use { s ->
                if (!protectStreamSocket(s)) return@withContext null
                try {
                    network.bindSocket(s)
                } catch (_: IOException) {
                    return@withContext null
                }
                s.soTimeout = readTimeoutMs.coerceAtLeast(100)
                s.connect(InetSocketAddress(server, DnsPacketParser.DNS_PORT), connectTimeoutMs.coerceAtLeast(100))

                val out = s.getOutputStream()
                val framed = frameTcpDnsMessage(payload)
                out.write(framed)
                out.flush()

                readFramedTcpDnsMessage(s.getInputStream())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            cancelHandle.dispose()
        }
    }

    companion object {
        fun frameTcpDnsMessage(payload: ByteArray): ByteArray {
            val len = payload.size
            val out = ByteArray(len + 2)
            out[0] = ((len ushr 8) and 0xFF).toByte()
            out[1] = (len and 0xFF).toByte()
            System.arraycopy(payload, 0, out, 2, len)
            return out
        }

        fun readFramedTcpDnsMessage(input: InputStream): ByteArray? {
            val dis = DataInputStream(input)
            val msgLen = try {
                dis.readUnsignedShort()
            } catch (_: EOFException) {
                return null
            }
            if (msgLen < 12 || msgLen > 65535) return null
            val response = ByteArray(msgLen)
            return try {
                dis.readFully(response)
                response
            } catch (_: EOFException) {
                null
            }
        }
    }
}

/**
 * Bounded, deadline-enforced DNS forwarder supporting network-bound sockets,
 * response validation, one retry on network generation change, and one upstream TCP-53 retry on TC=1.
 *
 * DNS server priority & privacy:
 * - Always prefers the active underlying network's configured DNS servers first (preserving
 *   ISP/enterprise/carrier NAT64/DNS64 resolution).
 * - Public fallback resolvers (Cloudflare / Google IPv4 or IPv6) are OPT-IN (disabled by default).
 *   They are queried ONLY when [allowPublicFallback] returns true AND either the network reports
 *   no valid DNS servers or all configured network servers fail within [DnsTuning.maxServerAttempts].
 * - When [allowPublicFallback] returns false (the default), Sentinel never silently sends DNS
 *   queries to third-party public resolvers; if configured network DNS fails, forwarding returns
 *   null so the VPN returns SERVFAIL.
 * - Note on IPv6-only NAT64/DNS64 networks: public IPv6 resolvers cannot synthesize carrier
 *   NAT64 AAAA records; they are strictly an opt-in last-resort fallback for native IPv6
 *   destinations when the carrier's DNS64 server is unreachable.
 */
class DnsUpstreamForwarder<N>(
    private val transport: DnsUpstreamTransport<N>,
    private val snapshotProvider: () -> UpstreamSnapshot<N>,
    private val diagnostics: VpnDiagnostics = VpnDiagnostics(),
    private val tuning: DnsTuning = DnsTuning(),
    private val fallbackServers: List<InetAddress> = DnsTuning.FALLBACK_DNS_SERVERS,
    private val fallbackIpv6Servers: List<InetAddress> = DnsTuning.FALLBACK_IPV6_DNS_SERVERS,
    private val allowPublicFallback: () -> Boolean = { false },
) {
    private val semaphore = Semaphore(tuning.maxConcurrentForwards)

    suspend fun forward(
        query: ParsedDnsPacket,
        upstreamQueryPayload: ByteArray,
        deliveryLimitBytes: Int,
    ): ByteArray? {
        val initialSnapshot = snapshotProvider()
        if (initialSnapshot.network == null) return null

        val acquired = withTimeoutOrNull(tuning.maxQueueWaitMs) {
            semaphore.acquire()
            true
        } ?: false
        if (!acquired) {
            diagnostics.upstreamTimeouts.incrementAndGet()
            return null
        }

        diagnostics.upstreamQueries.incrementAndGet()
        return try {
            withTimeoutOrNull(tuning.totalQueryDeadlineMs) {
                val firstTry = forwardOnSnapshot(initialSnapshot, query, upstreamQueryPayload, deliveryLimitBytes)
                if (firstTry != null) return@withTimeoutOrNull firstTry

                // If network changed while query was in flight, retry once on the new snapshot
                val latestSnapshot = snapshotProvider()
                if (latestSnapshot.network != null && latestSnapshot.generation != initialSnapshot.generation) {
                    forwardOnSnapshot(latestSnapshot, query, upstreamQueryPayload, deliveryLimitBytes)
                } else {
                    null
                }
            } ?: run {
                diagnostics.upstreamTimeouts.incrementAndGet()
                null
            }
        } finally {
            semaphore.release()
        }
    }

    private suspend fun forwardOnSnapshot(
        snapshot: UpstreamSnapshot<N>,
        query: ParsedDnsPacket,
        upstreamQueryPayload: ByteArray,
        deliveryLimitBytes: Int,
    ): ByteArray? {
        val network = snapshot.network ?: return null
        val configuredServers = LinkedHashSet<InetAddress>(snapshot.orderedDnsServers)
        val isIpv6OnlyDns = configuredServers.isNotEmpty() &&
            configuredServers.all { it is Inet6Address }
        val servers = LinkedHashSet<InetAddress>().apply {
            addAll(configuredServers)
            if (allowPublicFallback()) {
                when {
                    isIpv6OnlyDns -> addAll(fallbackIpv6Servers)
                    configuredServers.isEmpty() -> {
                        // When LinkProperties reports no DNS servers yet, include both IPv4 and IPv6
                        // fallbacks so IPv6-only networks are not stuck retrying IPv4-only addresses.
                        fallbackServers.firstOrNull()?.let(::add)
                        fallbackIpv6Servers.firstOrNull()?.let(::add)
                        addAll(fallbackServers)
                        addAll(fallbackIpv6Servers)
                    }
                    else -> addAll(fallbackServers)
                }
            }
        }.take(tuning.maxServerAttempts)

        for (server in servers) {
            diagnostics.upstreamAttempts.incrementAndGet()
            if (server !in configuredServers) {
                diagnostics.publicFallbackAttempts.incrementAndGet()
            }
            val udpResp = transport.sendUdp(
                network = network,
                server = server,
                payload = upstreamQueryPayload,
                timeoutMs = tuning.perUpstreamTimeoutMs.toInt(),
                maxReceiveBytes = tuning.upstreamUdpBufferSize,
            )
            if (udpResp != null && DnsPacketParser.validateUpstreamDnsResponse(query, udpResp)) {
                if (DnsPacketParser.isTruncatedResponse(udpResp)) {
                    diagnostics.tc1FromUpstream.incrementAndGet()
                    diagnostics.tc1TcpRetries.incrementAndGet()
                    val tcpResp = transport.sendTcp(
                        network = network,
                        server = server,
                        payload = upstreamQueryPayload,
                        connectTimeoutMs = tuning.tcpConnectTimeoutMs,
                        readTimeoutMs = tuning.tcpReadTimeoutMs,
                    )
                    if (tcpResp != null &&
                        tcpResp.size <= deliveryLimitBytes &&
                        DnsPacketParser.validateUpstreamDnsResponse(query, tcpResp)
                    ) {
                        diagnostics.tc1TcpRetrySuccess.incrementAndGet()
                        return tcpResp
                    }
                }
                return udpResp
            }
        }
        return null
    }
}
