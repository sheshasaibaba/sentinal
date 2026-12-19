package com.androidblocker.serious.core.blocker

import com.androidblocker.serious.core.blocker.vpn.NetworkCandidate
import com.androidblocker.serious.core.blocker.vpn.UpstreamNetworkSelector
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.net.InetAddress

class UnderlyingNetworkTrackerTest {

    @Test
    fun `prefers validated non-VPN network, excludes VPN, and falls back to captive portal`() {
        var changeEvents = 0
        val selector = UpstreamNetworkSelector<String>(
            excludedDnsHost = "10.0.0.2",
            onSelectionChanged = { changeEvents++ },
        )

        val vpnDns = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 2))
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val linkLocal = InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 1, 1))
        val captiveDns = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 1))
        val cellDns = InetAddress.getByAddress(byteArrayOf(10, 20, 30, 40))

        // VPN candidate must be ignored
        selector.upsertCandidate(
            NetworkCandidate("vpn0", hasInternet = true, isVpn = true, isValidated = true, dnsServers = listOf(vpnDns)),
        )
        assertNull(selector.currentSnapshot().network)

        // Unvalidated captive portal with INTERNET is selected as fallback
        selector.upsertCandidate(
            NetworkCandidate(
                "wifi_captive",
                hasInternet = true,
                isVpn = false,
                isValidated = false,
                dnsServers = listOf(vpnDns, loopback, linkLocal, captiveDns),
            ),
        )
        val s1 = selector.currentSnapshot()
        assertEquals("wifi_captive", s1.network)
        assertEquals(listOf(captiveDns), s1.orderedDnsServers)
        assertEquals(1L, s1.generation)

        // Validated cellular network takes precedence over unvalidated Wi-Fi
        selector.upsertCandidate(
            NetworkCandidate("cell0", hasInternet = true, isVpn = false, isValidated = true, dnsServers = listOf(cellDns)),
            activeNonVpnNetwork = "wifi_captive",
        )
        val s2 = selector.currentSnapshot()
        assertEquals("cell0", s2.network)
        assertEquals(listOf(cellDns), s2.orderedDnsServers)
        assertEquals(2L, s2.generation)

        // Removing cell0 falls back to wifi_captive and bumps generation
        selector.removeCandidate("cell0")
        val s3 = selector.currentSnapshot()
        assertEquals("wifi_captive", s3.network)
        assertEquals(3L, s3.generation)

        // Idempotent clear
        selector.clear()
        assertNull(selector.currentSnapshot().network)
        assertEquals(4, changeEvents)
    }
}
