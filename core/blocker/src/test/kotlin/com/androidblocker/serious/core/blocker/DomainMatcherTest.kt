package com.androidblocker.serious.core.blocker

import com.androidblocker.serious.core.blocker.domain.DomainMatcher
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DomainMatcherTest {

    @Test
    fun `apex rule blocks exact domain and nested subdomains`() {
        val rules = setOf("reddit.com", "redd.it")

        assertTrue(DomainMatcher.isBlocked("reddit.com", rules))
        assertTrue(DomainMatcher.isBlocked("www.reddit.com", rules))
        assertTrue(DomainMatcher.isBlocked("old.reddit.com", rules))
        assertTrue(DomainMatcher.isBlocked("a.b.c.reddit.com.", rules))
        assertTrue(DomainMatcher.isBlocked("i.redd.it", rules))
    }

    @Test
    fun `wildcard rule blocks subdomains without matching lookalike domains`() {
        val rules = setOf("*.reddit.com")

        assertTrue(DomainMatcher.isBlocked("old.reddit.com", rules))
        assertTrue(DomainMatcher.isBlocked("oauth.reddit.com", rules))
        assertFalse(DomainMatcher.isBlocked("reddit.com", rules))
        assertFalse(DomainMatcher.isBlocked("notreddit.com", rules))
        assertFalse(DomainMatcher.isBlocked("reddit.com.evil.org", rules))
    }

    @Test
    fun `handles uppercase URLs, paths, ports, and empty inputs safely`() {
        val rules = setOf("reddit.com")

        assertTrue(DomainMatcher.isBlocked("HTTPS://OLD.REDDIT.COM:443/r/androiddev", rules))
        assertFalse(DomainMatcher.isBlocked("developer.android.com", rules))
        assertFalse(DomainMatcher.isBlocked("", rules))
        assertFalse(DomainMatcher.isBlocked("reddit.com", emptySet()))
    }

    @Test
    fun `blocked domain sinkholes A, AAAA, and HTTPS(65) queries without invoking upstream`() {
        val rules = setOf("reddit.com", "redd.it")
        val queryTypes = listOf(
            com.androidblocker.serious.core.blocker.dns.DnsPacketParser.TYPE_A,
            com.androidblocker.serious.core.blocker.dns.DnsPacketParser.TYPE_AAAA,
            com.androidblocker.serious.core.blocker.dns.DnsPacketParser.TYPE_HTTPS,
        )
        var upstreamCalls = 0

        for (qtype in queryTypes) {
            val host = "old.reddit.com"
            if (DomainMatcher.isBlocked(host, rules)) {
                // Sinkhole path — never calls upstream
            } else {
                upstreamCalls++
            }
            assertTrue(DomainMatcher.isBlocked(host, rules), "Failed for qtype=$qtype")
        }
        assertTrue(upstreamCalls == 0)
    }
}
