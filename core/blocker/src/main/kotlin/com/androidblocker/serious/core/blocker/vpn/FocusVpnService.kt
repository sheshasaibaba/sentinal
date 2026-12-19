package com.androidblocker.serious.core.blocker.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.androidblocker.serious.core.blocker.BlockerRuntimeBridge
import com.androidblocker.serious.core.blocker.R
import com.androidblocker.serious.core.blocker.dns.AndroidSocketDnsTransport
import com.androidblocker.serious.core.blocker.dns.DnsPacketParser
import com.androidblocker.serious.core.blocker.dns.DnsResponseCache
import com.androidblocker.serious.core.blocker.dns.DnsTuning
import com.androidblocker.serious.core.blocker.dns.DnsUpstreamForwarder
import com.androidblocker.serious.core.blocker.dns.ParsedDnsPacket
import com.androidblocker.serious.core.blocker.domain.DomainMatcher
import com.androidblocker.serious.core.data.model.BlockSource
import com.androidblocker.serious.core.data.repository.DefaultBlockRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Hardened on-device split-DNS VpnService:
 * - Routes ONLY virtual DNS (10.0.0.2/32) through TUN (MTU 1500).
 * - Immediately rejects TCP segments to 10.0.0.2 (port 853 DoT, port 53) with RFC 9293 TCP RST.
 * - Uses UnderlyingNetworkTracker (registerNetworkCallback + setUnderlyingNetworks), zero cm.allNetworks.
 * - Bounded Semaphore concurrency, network-bound protected sockets, EDNS 1232B clamp,
 *   TTL-respecting generation-safe DnsResponseCache, and SERVFAIL on every failure path.
 */
class FocusVpnService : VpnService() {

    private var serviceScope: CoroutineScope = newScope()
    private val blockedDomainsRef = AtomicReference<HashSet<String>>(HashSet(DefaultBlockRules.domains))
    private val tuning = DnsTuning()
    private val diagnostics = VpnDiagnostics()
    private val dnsCache = DnsResponseCache(
        maxEntries = tuning.cacheMaxEntries,
        ttlMinSeconds = tuning.ttlMinSeconds,
        ttlMaxSeconds = tuning.ttlMaxSeconds,
        negativeTtlSeconds = tuning.negativeTtlSeconds,
        nowElapsedMs = SystemClock::elapsedRealtime,
    )

    private var networkTracker: AndroidUnderlyingNetworkTracker? = null
    private var vpnInterface: ParcelFileDescriptor? = null
    private var packetLoopJob: Job? = null
    private var rulesObserverJob: Job? = null
    private var diagnosticsJob: Job? = null
    private val recentBlockLogs = ConcurrentHashMap<String, Long>()

    private fun newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun isAppDebuggable(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVpn()
            return START_NOT_STICKY
        }

        if (!serviceScope.isActive) {
            serviceScope = newScope()
        }

        startForegroundNotification()
        observeBlocklist()
        startVpnTunnel()
        return START_STICKY
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeBlocklist() {
        rulesObserverJob?.cancel()
        val repo = BlockerRuntimeBridge.blocklistRepository ?: return
        rulesObserverJob = serviceScope.launch {
            repo.observeEnabledDomainPatterns().collectLatest { patterns ->
                blockedDomainsRef.set(HashSet(patterns))
                // Clear cache & bump generation so newly blocked domains cannot be served from cache
                dnsCache.invalidateAll()
            }
        }
    }

    private fun startVpnTunnel() {
        if (vpnInterface != null) return

        val builder = Builder()
            .setSession("Sentinel Local DNS")
            .setMtu(VPN_MTU)
            .setBlocking(true)
            .addAddress(VPN_ADDRESS, 32)
            .addDnsServer(VIRTUAL_DNS_SERVER)
            .addRoute(VIRTUAL_DNS_SERVER, 32)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        runCatching { builder.addDisallowedApplication(packageName) }

        val tun = builder.establish() ?: run {
            stopSelf()
            return
        }
        vpnInterface = tun
        BlockerRuntimeBridge.setVpnRunning(true)

        val debuggable = isAppDebuggable()
        val cm = getSystemService(ConnectivityManager::class.java)
        val tracker = AndroidUnderlyingNetworkTracker(
            connectivityManager = cm,
            applyUnderlyingNetworks = { nets -> setUnderlyingNetworks(nets) },
            diagnostics = diagnostics,
            isDebuggable = debuggable,
            excludedDnsHost = VIRTUAL_DNS_SERVER,
            onCacheInvalidate = { dnsCache.invalidateAll() },
        )
        networkTracker = tracker
        tracker.start()

        val transport = AndroidSocketDnsTransport(
            protectDatagramSocket = { socket -> protect(socket) },
            protectStreamSocket = { socket -> protect(socket) },
        )
        val forwarder = DnsUpstreamForwarder(
            transport = transport,
            snapshotProvider = tracker::currentSnapshot,
            diagnostics = diagnostics,
            tuning = tuning,
        )

        if (debuggable) {
            diagnosticsJob?.cancel()
            diagnosticsJob = serviceScope.launch {
                while (isActive) {
                    delay(DIAG_LOG_INTERVAL_MS)
                    Log.d(VpnDiagnostics.LOG_TAG, diagnostics.formatSnapshot())
                }
            }
        }

        packetLoopJob = serviceScope.launch {
            runPacketLoop(tun, forwarder)
            if (isActive) stopVpn()
        }
    }

    private fun runPacketLoop(
        tun: ParcelFileDescriptor,
        forwarder: DnsUpstreamForwarder<Network>,
    ) {
        val inputStream = FileInputStream(tun.fileDescriptor)
        val outputStream = FileOutputStream(tun.fileDescriptor)
        val readBuffer = ByteArray(DNS_READ_BUFFER_SIZE)
        val writeLock = Any()

        fun writeToTun(packet: ByteArray) {
            if (packet.size > DnsPacketParser.MAX_TUN_MTU) {
                diagnostics.oversizeWriteBlocked.incrementAndGet()
                return
            }
            synchronized(writeLock) {
                runCatching { outputStream.write(packet) }
            }
        }

        while (serviceScope.isActive) {
            val bytesRead = runCatching { inputStream.read(readBuffer) }.getOrElse { -1 }
            if (bytesRead <= 0) break

            val query = DnsPacketParser.parseIpv4UdpDnsQuery(readBuffer, bytesRead)
            if (query != null) {
                diagnostics.udp53Queries.incrementAndGet()
                handleUdpDnsQuery(readBuffer, bytesRead, query, forwarder, ::writeToTun)
                continue
            }

            // Handle any IPv4 TCP segment addressed to 10.0.0.2 with immediate RFC 9293 RST
            val tcp = DnsPacketParser.parseIpv4Tcp(readBuffer, bytesRead)
            if (tcp != null && tcp.destIp.contentEquals(VIRTUAL_DNS_IP_BYTES)) {
                if (tcp.isSyn && !tcp.isAck) {
                    when (tcp.destPort) {
                        DnsPacketParser.DOT_PORT -> diagnostics.tcp853SynCount.incrementAndGet()
                        DnsPacketParser.DNS_PORT -> diagnostics.tcp53SynCount.incrementAndGet()
                    }
                }
                diagnostics.recordNonUdp53(DnsPacketParser.PROTOCOL_TCP, tcp.destPort)
                val rst = DnsPacketParser.buildTcpRstResponse(tcp)
                if (rst != null) {
                    writeToTun(rst)
                    when (tcp.destPort) {
                        DnsPacketParser.DOT_PORT -> diagnostics.tcp853RstSent.incrementAndGet()
                        DnsPacketParser.DNS_PORT -> diagnostics.tcp53RstSent.incrementAndGet()
                        else -> diagnostics.otherTcpRstSent.incrementAndGet()
                    }
                }
                continue
            }

            // Count and drop all other non-UDP-53 packets (ICMP, other UDP ports, etc.)
            DnsPacketParser.parseIpv4ProtoAndDestPort(readBuffer, bytesRead)?.let { (proto, dport) ->
                diagnostics.recordNonUdp53(proto, dport)
            }
            diagnostics.otherDropped.incrementAndGet()
        }
    }

    private fun handleUdpDnsQuery(
        readBuffer: ByteArray,
        bytesRead: Int,
        query: ParsedDnsPacket,
        forwarder: DnsUpstreamForwarder<Network>,
        writeToTun: (ByteArray) -> Unit,
    ) {
        // 1. Blocked-domain check ALWAYS runs BEFORE cache and BEFORE any upstream call
        val blockedSet = blockedDomainsRef.get()
        if (DomainMatcher.isBlocked(query.domain, blockedSet)) {
            diagnostics.blockedSinkholes.incrementAndGet()
            val sinkhole = DnsPacketParser.buildSinkholeResponse(readBuffer, query)
            writeToTun(sinkhole)
            if (shouldLogBlock(query.domain)) {
                serviceScope.launch {
                    BlockerRuntimeBridge.blocklistRepository?.recordBlockEvent(
                        target = query.domain,
                        source = BlockSource.DNS_VPN,
                    )
                }
            }
            return
        }

        val originalPacketCopy = readBuffer.copyOf(bytesRead)
        val dnsQueryBytes = originalPacketCopy.copyOfRange(
            query.dnsPayloadOffset,
            query.dnsPayloadOffset + query.dnsPayloadLength,
        )
        val edns = DnsPacketParser.parseEdnsFromDnsQuery(dnsQueryBytes)
        val deliveryLimit = minOf(edns.clientUdpSize, DnsPacketParser.MAX_UDP_DELIVERY_PAYLOAD)
        val cacheKey = if (edns.isCacheEligibleQuery) {
            DnsResponseCache.buildKey(query, dnsQueryBytes, edns)
        } else {
            null
        }

        // 2. Cache lookup for eligible queries
        if (cacheKey != null) {
            val cached = dnsCache.get(cacheKey, query.transactionId)
            if (cached != null) {
                diagnostics.cacheHits.incrementAndGet()
                deliverOrTruncate(originalPacketCopy, query, cached, deliveryLimit, writeToTun)
                return
            }
            diagnostics.cacheMisses.incrementAndGet()
        }

        // 3. Upstream forwarding (bounded concurrency + deadline + SERVFAIL on failure)
        val cacheGeneration = dnsCache.currentGeneration()
        val upstreamQueryCopy = DnsPacketParser.clampEdnsUdpSizeCopy(
            dnsQuery = dnsQueryBytes,
            edns = edns,
            maxUdpSize = DnsPacketParser.EDNS_CLAMP_UDP_SIZE,
        )

        serviceScope.launch {
            val startMs = SystemClock.elapsedRealtime()
            val upstreamResponse = forwarder.forward(query, upstreamQueryCopy, deliveryLimit)
            diagnostics.recordForwardLatencyMs(SystemClock.elapsedRealtime() - startMs)

            if (upstreamResponse == null) {
                diagnostics.servFailSent.incrementAndGet()
                writeToTun(DnsPacketParser.buildServFailResponse(originalPacketCopy, query))
                return@launch
            }

            if (cacheKey != null) {
                dnsCache.put(cacheKey, upstreamResponse, cacheGeneration)
            }
            deliverOrTruncate(originalPacketCopy, query, upstreamResponse, deliveryLimit, writeToTun)
        }
    }

    private fun deliverOrTruncate(
        originalPacketCopy: ByteArray,
        query: ParsedDnsPacket,
        dnsResponsePayload: ByteArray,
        deliveryLimit: Int,
        writeToTun: (ByteArray) -> Unit,
    ) {
        if (dnsResponsePayload.size <= deliveryLimit) {
            writeToTun(DnsPacketParser.wrapDnsResponseInIpv4Udp(query, dnsResponsePayload))
        } else {
            diagnostics.oversizeTruncatedSent.incrementAndGet()
            writeToTun(DnsPacketParser.buildTruncatedResponse(originalPacketCopy, query))
        }
    }

    private fun shouldLogBlock(domain: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (recentBlockLogs.size > 256) recentBlockLogs.clear()
        val last = recentBlockLogs[domain]
        if (last != null && now - last < BLOCK_LOG_INTERVAL_MS) return false
        recentBlockLogs[domain] = now
        return true
    }

    private fun stopVpn() {
        if (isAppDebuggable() && vpnInterface != null) {
            Log.d(VpnDiagnostics.LOG_TAG, "STOP " + diagnostics.formatSnapshot())
        }
        diagnosticsJob?.cancel()
        diagnosticsJob = null
        packetLoopJob?.cancel()
        packetLoopJob = null
        rulesObserverJob?.cancel()
        rulesObserverJob = null
        networkTracker?.stop()
        networkTracker = null
        dnsCache.invalidateAll()
        runCatching { vpnInterface?.close() }
        vpnInterface = null
        BlockerRuntimeBridge.setVpnRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Sentinel Local DNS",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Persistent notification while on-device DNS filtering is active."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_sentinel_notification)
            .setContentTitle("Sentinel DNS Active")
            .setContentText("Filtering blocked domains locally at native speed.")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_START = "com.androidblocker.serious.action.FOCUS_VPN_START"
        const val ACTION_STOP = "com.androidblocker.serious.action.FOCUS_VPN_STOP"

        private const val CHANNEL_ID = "focusshield_vpn_channel"
        private const val NOTIFICATION_ID = 1001
        private const val BLOCK_LOG_INTERVAL_MS = 10_000L
        private const val DIAG_LOG_INTERVAL_MS = 10_000L
        private const val VPN_MTU = DnsPacketParser.MAX_TUN_MTU
        private const val DNS_READ_BUFFER_SIZE = 1500
        // RFC 2544 range avoids colliding with 10.0.0.0/24 home Wi-Fi routers (Rogers/Xfinity/Comcast)
        private const val VPN_ADDRESS = "198.18.0.1"
        private const val VIRTUAL_DNS_SERVER = "198.18.0.2"
        private val VIRTUAL_DNS_IP_BYTES = byteArrayOf(198.toByte(), 18, 0, 2)

        fun start(context: Context) {
            val intent = Intent(context, FocusVpnService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FocusVpnService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
