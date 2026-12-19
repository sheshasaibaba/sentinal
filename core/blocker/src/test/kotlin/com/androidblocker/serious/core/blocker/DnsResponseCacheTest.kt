package com.androidblocker.serious.core.blocker

import com.androidblocker.serious.core.blocker.dns.DnsCacheKey
import com.androidblocker.serious.core.blocker.dns.DnsResponseCache
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong

class DnsResponseCacheTest {

    @Test
    fun `hit rewrites TXID, expires via fake clock, evicts LRU, rejects SERVFAIL and TC and stale generation`() {
        val fakeClock = AtomicLong(1_000L)
        val cache = DnsResponseCache(
            maxEntries = 2,
            ttlMinSeconds = 10,
            ttlMaxSeconds = 60,
            negativeTtlSeconds = 30,
            nowElapsedMs = fakeClock::get,
        )

        val key1 = DnsCacheKey("example.com", 1, 1, rd = true, cd = false, hasEdns = false)
        val key2 = DnsCacheKey("kotlinlang.org", 1, 1, rd = true, cd = false, hasEdns = false)
        val key3 = DnsCacheKey("android.com", 1, 1, rd = true, cd = false, hasEdns = false)

        val gen0 = cache.currentGeneration()
        val resp1 = buildPositiveResponse("example.com", txId = 0x1111, ttlSec = 25)
        assertTrue(cache.put(key1, resp1, gen0))

        // Hit rewrites TXID to incoming 0xABCD
        val hit = cache.get(key1, 0xABCD)
        assertNotNull(hit)
        assertEquals(0xAB, hit!![0].toInt() and 0xFF)
        assertEquals(0xCD, hit[1].toInt() and 0xFF)

        // SERVFAIL and TC=1 must NOT be cached
        val servFail = resp1.copyOf().also { it[3] = ((it[3].toInt() and 0xF0) or 2).toByte() }
        assertFalse(cache.put(key2, servFail, gen0))
        val truncated = resp1.copyOf().also { it[2] = (it[2].toInt() or 0x02).toByte() }
        assertFalse(cache.put(key2, truncated, gen0))

        // LRU eviction (maxEntries = 2): insert key2, touch key1, insert key3 -> key2 evicted
        assertTrue(cache.put(key2, buildPositiveResponse("kotlinlang.org", 0x2222, 40), gen0))
        assertNotNull(cache.get(key1, 0x1000)) // key1 becomes MRU
        assertTrue(cache.put(key3, buildPositiveResponse("android.com", 0x3333, 40), gen0))
        assertNull(cache.get(key2, 0x2000))
        assertNotNull(cache.get(key1, 0x1001))

        // TTL expiry via fake clock (25s TTL -> expires at 1_000 + 25_000 = 26_000)
        fakeClock.set(26_000L)
        assertNull(cache.get(key1, 0x1002))

        // Stale-generation put() rejected after invalidateAll()
        val oldGen = cache.currentGeneration()
        cache.invalidateAll()
        assertFalse(cache.put(key1, resp1, oldGen))
        assertNull(cache.get(key1, 0x1003))
    }

    private fun buildPositiveResponse(domain: String, txId: Int, ttlSec: Int): ByteArray {
        val qname = ByteArrayOutputStream()
        for (label in domain.split(".")) {
            qname.write(label.length)
            qname.write(label.toByteArray(Charsets.US_ASCII))
        }
        qname.write(0)
        val out = ByteArrayOutputStream()
        val hdr = ByteArray(12)
        ByteBuffer.wrap(hdr).putShort(txId.toShort()).putShort(0x8180.toShort()).putShort(1).putShort(1).putShort(0).putShort(0)
        out.write(hdr)
        out.write(qname.toByteArray())
        out.write(byteArrayOf(0, 1, 0, 1))
        val rr = ByteArray(16)
        ByteBuffer.wrap(rr).putShort(0xC00C.toShort()).putShort(1).putShort(1).putInt(ttlSec).putShort(4)
            .put(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        out.write(rr)
        return out.toByteArray()
    }
}
