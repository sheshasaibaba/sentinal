package com.sentinel.app.core.blocker

import com.sentinel.app.core.blocker.accessibility.GuardAction
import com.sentinel.app.core.blocker.accessibility.GuardDecision
import com.sentinel.app.core.blocker.accessibility.ScreenGuardEvaluator
import com.sentinel.app.core.blocker.dns.AndroidSocketDnsTransport
import com.sentinel.app.core.blocker.dns.DnsCacheKey
import com.sentinel.app.core.blocker.dns.DnsPacketParser
import com.sentinel.app.core.blocker.dns.DnsResponseCache
import com.sentinel.app.core.blocker.dns.DnsTuning
import com.sentinel.app.core.blocker.dns.DnsUpstreamForwarder
import com.sentinel.app.core.blocker.dns.DnsUpstreamTransport
import com.sentinel.app.core.blocker.domain.BinaryDomainHashIndex
import com.sentinel.app.core.blocker.domain.DomainMatcher
import com.sentinel.app.core.blocker.usage.DailyUsageTracker
import com.sentinel.app.core.blocker.usage.UsageEventRecord
import com.sentinel.app.core.blocker.vpn.NetworkCandidate
import com.sentinel.app.core.blocker.vpn.UpstreamNetworkSelector
import com.sentinel.app.core.blocker.vpn.UpstreamSnapshot
import com.sentinel.app.core.blocker.vpn.VpnDiagnostics
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.util.Locale

class BlockerHardeningTest {

    @Test
    fun `ScreenGuardEvaluator blocks Sentinel Force Stop and Clear Storage dialogs while allowing unrelated apps and Accessibility list`() {
        val forceStopSentinel = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Force stop?", "If you force stop an app, it may misbehave.", "Cancel", "OK"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            isSentinelContextInSettings = true,
        )
        assertTrue(forceStopSentinel is GuardDecision.Block)
        assertEquals(GuardAction.BACK_AND_NOTIFY, (forceStopSentinel as GuardDecision.Block).action)

        // Unrelated app's Force Stop / Clear Data dialog must NOT be intercepted!
        val forceStopOtherApp = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Force stop?", "If you force stop an app, it may misbehave.", "Cancel", "OK"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            isSentinelContextInSettings = false,
        )
        assertEquals(GuardDecision.Allow, forceStopOtherApp)

        val clearDataSentinel = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Delete app data?", "All of this app's data will be deleted permanently.", "Cancel", "Delete"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            isSentinelContextInSettings = true,
        )
        assertTrue(clearDataSentinel is GuardDecision.Block)

        // Top-level Accessibility Settings list mentioning Sentinel must NOT trap the user
        val accessibilityList = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Accessibility", "Downloaded apps", "Sentinel", "TalkBack"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            eventClassName = "com.android.settings.accessibility.AccessibilitySettings",
        )
        assertEquals(GuardDecision.Allow, accessibilityList)

        val vpnSettings = ScreenGuardEvaluator.evaluate(
            packageName = ScreenGuardEvaluator.SETTINGS_PACKAGE,
            visibleTexts = listOf("Sentinel Local DNS", "Disconnect VPN", "Forget VPN"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
            eventClassName = "com.android.settings.vpn2.VpnSettings",
        )
        assertTrue(vpnSettings is GuardDecision.Block)

        val miuiSecurity = ScreenGuardEvaluator.evaluate(
            packageName = "com.miui.securitycenter",
            visibleTexts = listOf("Sentinel", "Clear data"),
            blockedDomains = emptySet(),
            blockedKeywords = emptySet(),
            isStrictAntiTamperEnforced = true,
        )
        assertTrue(miuiSecurity is GuardDecision.Block)
    }

    @Test
    fun `DomainMatcher compiled rules and Turkish locale handle mixed-case, wildcards, and fragments`() {
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            val compiled = DomainMatcher.compile(listOf("instagram.com", "*.reddit.com", "https://X.COM/home#top"))
            assertTrue(DomainMatcher.isBlocked("INSTAGRAM.COM", compiled))
            assertTrue(DomainMatcher.isBlocked("www.InStAgRaM.cOm", compiled))
            assertTrue(DomainMatcher.isBlocked("old.reddit.com", compiled))
            assertFalse(DomainMatcher.isBlocked("reddit.com", compiled)) // strict wildcard *.reddit.com
            assertTrue(DomainMatcher.isBlocked("user@x.com:443/feed#section", compiled))
            assertFalse(DomainMatcher.isBlocked("developer.android.com", compiled))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun `DailyUsageTracker multi-activity ACTIVITY_STOPPED never wipes active sibling activity`() {
        val pkg = "com.google.android.youtube"
        val t0 = 1_000_000L
        val events = listOf(
            UsageEventRecord(pkg, DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, t0, className = "MainActivity"),
            UsageEventRecord(pkg, DailyUsageTracker.EVENT_MOVE_TO_BACKGROUND, t0 + 10_000L, className = "MainActivity"),
            UsageEventRecord(pkg, DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, t0 + 10_050L, className = "PlayerActivity"),
            // Activity A stops AFTER Activity B resumed: must NOT close PlayerActivity's session!
            UsageEventRecord(pkg, DailyUsageTracker.EVENT_ACTIVITY_STOPPED, t0 + 10_500L, className = "MainActivity"),
        )
        val totals = DailyUsageTracker.aggregateUsageMs(events, nowEpochMs = t0 + 130_050L)
        // Expected: 10_000ms (MainActivity) + 120_000ms (PlayerActivity) = 130_000ms
        assertEquals(130_000L, totals[pkg])
    }

    @Test
    fun `DailyUsageTracker clamps pre-midnight sessions and closes on DEVICE_SHUTDOWN`() {
        val pkg = "com.reddit.frontpage"
        val midnight = 10_000_000L
        val events = listOf(
            // Opened 30 minutes before midnight, shut down 15 minutes after midnight
            UsageEventRecord(pkg, DailyUsageTracker.EVENT_MOVE_TO_FOREGROUND, midnight - 30 * 60_000L, className = "Main"),
            UsageEventRecord(null, DailyUsageTracker.EVENT_DEVICE_SHUTDOWN, midnight + 15 * 60_000L),
        )
        val totals = DailyUsageTracker.aggregateUsageMs(
            events = events,
            nowEpochMs = midnight + 60 * 60_000L,
            windowStartMs = midnight,
        )
        assertEquals(15 * 60_000L, totals[pkg])
    }

    @Test
    fun `UpstreamNetworkSelector prefers Wi-Fi over Cellular when activeNonVpnNetwork is null and accepts IPv6 DNS`() {
        val selector = UpstreamNetworkSelector<String>(excludedDnsHost = "198.18.0.2")
        val cellularDns = InetAddress.getByName("2606:4700:4700::1111")
        val wifiDns = InetAddress.getByName("8.8.8.8")

        selector.upsertCandidate(
            NetworkCandidate(
                network = "cellular",
                hasInternet = true,
                isVpn = false,
                isValidated = true,
                dnsServers = listOf(cellularDns),
                transportPriority = UpstreamNetworkSelector.PRIORITY_CELLULAR,
                isNotMetered = false,
            ),
            activeNonVpnNetwork = null,
        )
        assertEquals("cellular", selector.currentSnapshot().network)
        assertEquals(listOf(cellularDns), selector.currentSnapshot().orderedDnsServers)

        selector.upsertCandidate(
            NetworkCandidate(
                network = "wifi",
                hasInternet = true,
                isVpn = false,
                isValidated = true,
                dnsServers = listOf(wifiDns, InetAddress.getByName("198.18.0.2")),
                transportPriority = UpstreamNetworkSelector.PRIORITY_WIFI,
                isNotMetered = true,
            ),
            activeNonVpnNetwork = null,
        )
        assertEquals("wifi", selector.currentSnapshot().network)
        assertEquals(listOf(wifiDns), selector.currentSnapshot().orderedDnsServers)
    }

    @Test
    fun `UpstreamNetworkSelector prefers Android active network and falls back to Cellular when Wi-Fi has no internet or captive portal`() {
        val selector = UpstreamNetworkSelector<String>(excludedDnsHost = "198.18.0.2")
        val cellDns = InetAddress.getByName("10.0.0.1")
        val wifiDns = InetAddress.getByName("192.168.1.1")

        // 1. Wi-Fi connected with NO internet (isValidated=false), Cellular validated -> Cellular wins.
        selector.upsertCandidate(
            NetworkCandidate("wifi", hasInternet = true, isVpn = false, isValidated = false, dnsServers = listOf(wifiDns), transportPriority = UpstreamNetworkSelector.PRIORITY_WIFI, isNotMetered = true),
            activeNonVpnNetwork = "cellular",
        )
        selector.upsertCandidate(
            NetworkCandidate("cellular", hasInternet = true, isVpn = false, isValidated = true, dnsServers = listOf(cellDns), transportPriority = UpstreamNetworkSelector.PRIORITY_CELLULAR, isNotMetered = false),
            activeNonVpnNetwork = "cellular",
        )
        assertEquals("cellular", selector.currentSnapshot().network)

        // 2. Both validated, Android reports Cellular as active underlying network -> Cellular STILL wins.
        selector.upsertCandidate(
            NetworkCandidate("wifi", hasInternet = true, isVpn = false, isValidated = true, dnsServers = listOf(wifiDns), transportPriority = UpstreamNetworkSelector.PRIORITY_WIFI, isNotMetered = true),
            activeNonVpnNetwork = "cellular",
        )
        assertEquals("cellular", selector.currentSnapshot().network)

        // 3. Wi-Fi behind captive portal vs validated Cellular -> Cellular wins even if activeNonVpnNetwork is null.
        selector.upsertCandidate(
            NetworkCandidate("wifi", hasInternet = true, isVpn = false, isValidated = true, dnsServers = listOf(wifiDns), transportPriority = UpstreamNetworkSelector.PRIORITY_WIFI, isNotMetered = true, isCaptivePortal = true),
            activeNonVpnNetwork = null,
        )
        assertEquals("cellular", selector.currentSnapshot().network)

        // 4. Transition: Wi-Fi clears captive portal and becomes active -> switches cleanly to Wi-Fi.
        selector.upsertCandidate(
            NetworkCandidate("wifi", hasInternet = true, isVpn = false, isValidated = true, dnsServers = listOf(wifiDns), transportPriority = UpstreamNetworkSelector.PRIORITY_WIFI, isNotMetered = true, isCaptivePortal = false),
            activeNonVpnNetwork = "wifi",
        )
        assertEquals("wifi", selector.currentSnapshot().network)
    }

    @Test
    fun `DnsUpstreamForwarder retries upstream over TCP-53 on TC=1 and respects deliveryLimit`() = runTest {
        val rawPkt = buildMinimalUdpDnsQueryPacket("example.com")
        val parsed = DnsPacketParser.parseIpv4UdpDnsQuery(rawPkt)!!
        val queryPayload = rawPkt.copyOfRange(parsed.dnsPayloadOffset, parsed.dnsPayloadOffset + parsed.dnsPayloadLength)

        val truncatedUdp = buildSimpleAResponse(txId = parsed.transactionId, ttl = 60).also {
            it[2] = (it[2].toInt() or 0x02).toByte() // Set TC=1
        }
        val fullTcp = buildSimpleAResponse(txId = parsed.transactionId, ttl = 120)

        var tcpCalls = 0
        val transport = object : DnsUpstreamTransport<String> {
            override suspend fun sendUdp(network: String, server: InetAddress, payload: ByteArray, timeoutMs: Int, maxReceiveBytes: Int): ByteArray =
                truncatedUdp

            override suspend fun sendTcp(network: String, server: InetAddress, payload: ByteArray, connectTimeoutMs: Int, readTimeoutMs: Int): ByteArray {
                tcpCalls++
                return fullTcp
            }
        }
        val diag = VpnDiagnostics()
        val carrierDns = InetAddress.getByName("192.168.1.1")
        val forwarder = DnsUpstreamForwarder(
            transport = transport,
            snapshotProvider = { UpstreamSnapshot("wifi", listOf(carrierDns), generation = 1L) },
            diagnostics = diag,
        )

        // TCP response fits within deliveryLimit -> returns full TCP payload
        val resolved = forwarder.forward(parsed, queryPayload, deliveryLimitBytes = 512)
        assertNotNull(resolved)
        assertArrayEquals(fullTcp, resolved)
        assertEquals(1, tcpCalls)
        assertEquals(1L, diag.tc1FromUpstream.get())
        assertEquals(1L, diag.tc1TcpRetries.get())
        assertEquals(1L, diag.tc1TcpRetrySuccess.get())

        // TCP response larger than deliveryLimit -> falls back to truncated UDP response
        val tooSmallLimit = forwarder.forward(parsed, queryPayload, deliveryLimitBytes = fullTcp.size - 1)
        assertNotNull(tooSmallLimit)
        assertTrue(DnsPacketParser.isTruncatedResponse(tooSmallLimit!!))

        // Verify RFC 1035 2-byte TCP framing round-trip
        val framed = AndroidSocketDnsTransport.frameTcpDnsMessage(fullTcp)
        val unframed = AndroidSocketDnsTransport.readFramedTcpDnsMessage(ByteArrayInputStream(framed))
        assertArrayEquals(fullTcp, unframed)
    }

    @Test
    fun `DnsUpstreamForwarder prefers configured network DNS and handles IPv6-only NAT64 DNS64 safely`() = runTest {
        val rawPkt = buildMinimalUdpDnsQueryPacket("example.com")
        val parsed = DnsPacketParser.parseIpv4UdpDnsQuery(rawPkt)!!
        val queryPayload = rawPkt.copyOfRange(parsed.dnsPayloadOffset, parsed.dnsPayloadOffset + parsed.dnsPayloadLength)
        val okResp = buildSimpleAResponse(txId = parsed.transactionId, ttl = 60)

        val nat64CarrierDns = InetAddress.getByName("2001:db8:64::64")
        val publicV6Fallback = InetAddress.getByName("2606:4700:4700::1111")
        val attempted = mutableListOf<InetAddress>()

        // 1. Carrier IPv6 DNS64 succeeds -> public fallback is NEVER queried
        val diag1 = VpnDiagnostics()
        val forwarder1 = DnsUpstreamForwarder(
            transport = object : DnsUpstreamTransport<String> {
                override suspend fun sendUdp(network: String, server: InetAddress, payload: ByteArray, timeoutMs: Int, maxReceiveBytes: Int): ByteArray? {
                    attempted.add(server)
                    return if (server == nat64CarrierDns) okResp else null
                }
                override suspend fun sendTcp(network: String, server: InetAddress, payload: ByteArray, connectTimeoutMs: Int, readTimeoutMs: Int): ByteArray? = null
            },
            snapshotProvider = { UpstreamSnapshot("cell-v6", listOf(nat64CarrierDns), generation = 1L) },
            diagnostics = diag1,
            fallbackIpv6Servers = listOf(publicV6Fallback),
        )
        assertNotNull(forwarder1.forward(parsed, queryPayload, deliveryLimitBytes = 1232))
        assertEquals(listOf(nat64CarrierDns), attempted)
        assertEquals(0L, diag1.publicFallbackAttempts.get())

        // 2. Default (allowPublicFallback = false): carrier IPv6 DNS64 fails -> fails closed,
        //    ZERO third-party public resolver queries sent.
        attempted.clear()
        val diagDefault = VpnDiagnostics()
        val forwarderDefault = DnsUpstreamForwarder(
            transport = object : DnsUpstreamTransport<String> {
                override suspend fun sendUdp(network: String, server: InetAddress, payload: ByteArray, timeoutMs: Int, maxReceiveBytes: Int): ByteArray? {
                    attempted.add(server)
                    return null
                }
                override suspend fun sendTcp(network: String, server: InetAddress, payload: ByteArray, connectTimeoutMs: Int, readTimeoutMs: Int): ByteArray? = null
            },
            snapshotProvider = { UpstreamSnapshot("cell-v6", listOf(nat64CarrierDns), generation = 1L) },
            diagnostics = diagDefault,
            fallbackIpv6Servers = listOf(publicV6Fallback),
            tuning = DnsTuning(maxServerAttempts = 2),
        )
        assertNull(forwarderDefault.forward(parsed, queryPayload, deliveryLimitBytes = 1232))
        assertEquals(listOf(nat64CarrierDns), attempted)
        assertEquals(0L, diagDefault.publicFallbackAttempts.get())

        // 3. Explicit opt-in (allowPublicFallback = true): carrier IPv6 DNS64 fails ->
        //    only IPv6 fallback is tried (never IPv4 on IPv6-only network).
        attempted.clear()
        val diagOptIn = VpnDiagnostics()
        val forwarderOptIn = DnsUpstreamForwarder(
            transport = object : DnsUpstreamTransport<String> {
                override suspend fun sendUdp(network: String, server: InetAddress, payload: ByteArray, timeoutMs: Int, maxReceiveBytes: Int): ByteArray? {
                    attempted.add(server)
                    return if (server == publicV6Fallback) okResp else null
                }
                override suspend fun sendTcp(network: String, server: InetAddress, payload: ByteArray, connectTimeoutMs: Int, readTimeoutMs: Int): ByteArray? = null
            },
            snapshotProvider = { UpstreamSnapshot("cell-v6", listOf(nat64CarrierDns), generation = 1L) },
            diagnostics = diagOptIn,
            fallbackIpv6Servers = listOf(publicV6Fallback),
            allowPublicFallback = { true },
        )
        assertNotNull(forwarderOptIn.forward(parsed, queryPayload, deliveryLimitBytes = 1232))
        assertEquals(listOf(nat64CarrierDns, publicV6Fallback), attempted)
        assertTrue(attempted.all { it is Inet6Address })
        assertEquals(1L, diagOptIn.publicFallbackAttempts.get())

        // 4. Empty network DNS list with default opt-in OFF -> fails closed, zero public queries.
        attempted.clear()
        val diagEmptyDefault = VpnDiagnostics()
        val forwarderEmptyDefault = DnsUpstreamForwarder(
            transport = object : DnsUpstreamTransport<String> {
                override suspend fun sendUdp(network: String, server: InetAddress, payload: ByteArray, timeoutMs: Int, maxReceiveBytes: Int): ByteArray? {
                    attempted.add(server)
                    return okResp
                }
                override suspend fun sendTcp(network: String, server: InetAddress, payload: ByteArray, connectTimeoutMs: Int, readTimeoutMs: Int): ByteArray? = null
            },
            snapshotProvider = { UpstreamSnapshot("empty-net", emptyList(), generation = 1L) },
            diagnostics = diagEmptyDefault,
        )
        assertNull(forwarderEmptyDefault.forward(parsed, queryPayload, deliveryLimitBytes = 1232))
        assertTrue(attempted.isEmpty())
        assertEquals(0L, diagEmptyDefault.publicFallbackAttempts.get())
    }

    @Test
    fun `DnsResponseCache rejects TTL=0 and enforces maxResponseSize on lookup`() {
        var now = 1_000L
        val cache = DnsResponseCache(nowElapsedMs = { now })
        val key = DnsCacheKey("example.com", 1, 1, rd = true, cd = false, hasEdns = true)

        val ttl0Resp = buildSimpleAResponse(txId = 0x1234, ttl = 0)
        assertFalse(cache.put(key, ttl0Resp, cache.currentGeneration()))

        val ttl60Resp = buildSimpleAResponse(txId = 0x1234, ttl = 60)
        assertTrue(cache.put(key, ttl60Resp, cache.currentGeneration()))
        assertNotNull(cache.get(key, incomingTransactionId = 0x5678, maxResponseSize = 512))
        // Client with smaller deliveryLimit than cached payload gets a cache miss instead of TC=1 loop
        assertNull(cache.get(key, incomingTransactionId = 0x5678, maxResponseSize = ttl60Resp.size - 1))
    }

    @Test
    fun `BinaryDomainHashIndex memory-maps 936k adult asset with fast lookups and zero false positives on common sites`() {
        val assetFile = java.io.File("src/main/assets/${BinaryDomainHashIndex.DEFAULT_ASSET_NAME}")
        assertTrue(assetFile.exists(), "Expected compiled adult_domains_v1.bin at ${assetFile.absolutePath}")

        val index = java.io.FileInputStream(assetFile).use { fis ->
            val mapped = fis.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0L, assetFile.length())
            BinaryDomainHashIndex.fromByteBuffer(mapped)
        }
        assertNotNull(index)
        assertTrue(index!!.size > 900_000, "Expected >900k collapsed root domains, got ${index.size}")

        val compiled = DomainMatcher.compile(listOf("reddit.com"), adultIndex = index)

        // Matches user rules, curated adult domains, porn.txt entries, and their subdomains
        assertTrue(DomainMatcher.isBlocked("old.reddit.com", compiled))
        assertTrue(DomainMatcher.isBlocked("pornhub.com", compiled))
        assertTrue(DomainMatcher.isBlocked("www.xvideos.com", compiled))
        assertTrue(DomainMatcher.isBlocked("cdn.sub.xhamster.com", compiled))
        assertTrue(DomainMatcher.isBlocked("0-0-adult-superstore.com", compiled))
        assertTrue(DomainMatcher.isBlocked("sub.0-0-adult-superstore.com", compiled))

        // Common legitimate sites must NOT be blocked
        val safeSites = listOf(
            "google.com", "www.google.com", "wikipedia.org", "developer.android.com",
            "github.com", "stackoverflow.com", "youtube.com", "nytimes.com", "example.com",
        )
        for (site in safeSites) {
            assertFalse(DomainMatcher.isBlocked(site, compiled), "False positive on $site")
        }

        // Corrupt buffer is rejected safely without throwing
        assertNull(BinaryDomainHashIndex.fromByteBuffer(java.nio.ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4))))
    }

    @Test
    fun `DnsPacketParser rejects fragmented IPv4 packets`() {
        val raw = buildMinimalUdpDnsQueryPacket("example.com")
        assertNotNull(DnsPacketParser.parseIpv4UdpDnsQuery(raw))
        // Set MF (More Fragments) bit in IPv4 flags/fragment-offset field (bytes 6..7)
        raw[6] = 0x20
        assertNull(DnsPacketParser.parseIpv4UdpDnsQuery(raw))
    }

    private fun buildSimpleAResponse(txId: Int, ttl: Int): ByteArray {
        val qname = byteArrayOf(7, 'e'.code.toByte(), 'x'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(), 3, 'c'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(), 0)
        val out = ByteArray(12 + qname.size + 4 + 16)
        out[0] = (txId ushr 8).toByte(); out[1] = txId.toByte()
        out[2] = 0x81.toByte(); out[3] = 0x80.toByte() // QR=1, NOERROR
        out[5] = 1 // QDCOUNT=1
        out[7] = 1 // ANCOUNT=1
        System.arraycopy(qname, 0, out, 12, qname.size)
        var p = 12 + qname.size
        out[p + 1] = 1; out[p + 3] = 1 // QTYPE=A, QCLASS=IN
        p += 4
        // Answer: compression pointer to offset 12 (0xC00C), TYPE=A, CLASS=IN, TTL, RDLEN=4, 1.2.3.4
        out[p] = 0xC0.toByte(); out[p + 1] = 0x0C
        out[p + 3] = 1; out[p + 5] = 1
        out[p + 6] = (ttl ushr 24).toByte(); out[p + 7] = (ttl ushr 16).toByte()
        out[p + 8] = (ttl ushr 8).toByte(); out[p + 9] = ttl.toByte()
        out[p + 11] = 4
        out[p + 12] = 1; out[p + 13] = 2; out[p + 14] = 3; out[p + 15] = 4
        return out
    }

    private fun buildMinimalUdpDnsQueryPacket(domain: String): ByteArray {
        val labels = domain.split('.')
        val qnameBytes = mutableListOf<Byte>()
        for (l in labels) {
            qnameBytes.add(l.length.toByte())
            l.forEach { qnameBytes.add(it.code.toByte()) }
        }
        qnameBytes.add(0)
        val dnsLen = 12 + qnameBytes.size + 4
        val udpLen = 8 + dnsLen
        val totalLen = 20 + udpLen
        val pkt = ByteArray(totalLen)
        pkt[0] = 0x45 // IPv4, IHL=5
        pkt[2] = (totalLen ushr 8).toByte(); pkt[3] = totalLen.toByte()
        pkt[9] = 17 // UDP
        pkt[20] = 0x30; pkt[21] = 0x39 // src port 12345
        pkt[22] = 0x00; pkt[23] = 53 // dst port 53
        pkt[24] = (udpLen ushr 8).toByte(); pkt[25] = udpLen.toByte()
        pkt[28] = 0x12; pkt[29] = 0x34 // TXID
        pkt[30] = 0x01; pkt[31] = 0x00 // RD=1
        pkt[33] = 1 // QDCOUNT=1
        for (i in qnameBytes.indices) pkt[40 + i] = qnameBytes[i]
        val qEnd = 40 + qnameBytes.size
        pkt[qEnd + 1] = 1; pkt[qEnd + 3] = 1 // A, IN
        return pkt
    }
}
