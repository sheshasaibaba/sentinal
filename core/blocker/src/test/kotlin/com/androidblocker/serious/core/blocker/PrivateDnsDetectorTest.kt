package com.androidblocker.serious.core.blocker

import com.androidblocker.serious.core.blocker.dns.PrivateDnsDetector
import com.androidblocker.serious.core.blocker.dns.PrivateDnsMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PrivateDnsDetectorTest {

    @Test
    fun `detects strict custom Private DNS hostname as bypassing local UDP DNS`() {
        val status = PrivateDnsDetector.evaluateMode(
            modeRaw = "hostname",
            specifierRaw = "dns.google",
            linkPrivateDnsActive = true,
        )
        assertEquals(PrivateDnsMode.STRICT_HOSTNAME, status.mode)
        assertEquals("dns.google", status.serverHost)
        assertTrue(status.bypassesLocalDnsVpn)
    }

    @Test
    fun `opportunistic Private DNS warns only when active on current link`() {
        val active = PrivateDnsDetector.evaluateMode(
            modeRaw = "opportunistic",
            specifierRaw = null,
            linkPrivateDnsActive = true,
            linkServerName = "one.one.one.one",
        )
        assertEquals(PrivateDnsMode.OPPORTUNISTIC, active.mode)
        assertEquals("one.one.one.one", active.serverHost)
        assertTrue(active.bypassesLocalDnsVpn)

        val inactive = PrivateDnsDetector.evaluateMode(
            modeRaw = "opportunistic",
            specifierRaw = null,
            linkPrivateDnsActive = false,
        )
        assertEquals(PrivateDnsMode.OPPORTUNISTIC, inactive.mode)
        assertFalse(inactive.bypassesLocalDnsVpn)
    }

    @Test
    fun `off mode reports no Private DNS bypass`() {
        val off = PrivateDnsDetector.evaluateMode(
            modeRaw = "off",
            specifierRaw = "dns.google",
            linkPrivateDnsActive = false,
        )
        assertEquals(PrivateDnsMode.OFF, off.mode)
        assertNull(off.serverHost)
        assertFalse(off.bypassesLocalDnsVpn)
    }
}
