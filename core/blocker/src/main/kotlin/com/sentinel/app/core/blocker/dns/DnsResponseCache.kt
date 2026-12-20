package com.sentinel.app.core.blocker.dns

import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class DnsCacheKey(
    val qnameLower: String,
    val qtype: Int,
    val qclass: Int,
    val rd: Boolean,
    val cd: Boolean,
    val hasEdns: Boolean,
)

/**
 * Thread-safe, bounded LRU DNS response cache with injectable monotonic clock and
 * generation-guarded insertion to prevent pre-invalidation in-flight queries from
 * repopulating stale entries after a blocklist or network change.
 *
 * Served lifetime is capped at [MAX_SERVED_LIFETIME_SEC] (60s) since raw response bytes
 * are reused without rewriting individual RR TTL fields inside compressed DNS payloads.
 */
class DnsResponseCache(
    private val maxEntries: Int = 256,
    private val ttlMinSeconds: Int = 10,
    private val ttlMaxSeconds: Int = 60,
    private val negativeTtlSeconds: Int = 30,
    private val nowElapsedMs: () -> Long,
) {
    private data class Entry(
        val responseBytes: ByteArray,
        val expiresAtElapsedMs: Long,
    )

    private val lock = Any()
    private val generation = AtomicLong(0L)
    private val map = object : LinkedHashMap<DnsCacheKey, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<DnsCacheKey, Entry>?): Boolean {
            return size > maxEntries
        }
    }

    fun currentGeneration(): Long = generation.get()

    fun invalidateAll() {
        generation.incrementAndGet()
        synchronized(lock) {
            map.clear()
        }
    }

    fun get(
        key: DnsCacheKey,
        incomingTransactionId: Int,
        maxResponseSize: Int = Int.MAX_VALUE,
    ): ByteArray? {
        val now = nowElapsedMs()
        val entry = synchronized(lock) {
            val found = map[key] ?: return null
            if (now >= found.expiresAtElapsedMs) {
                map.remove(key)
                return null
            }
            if (found.responseBytes.size > maxResponseSize) {
                return null
            }
            found
        }
        val copy = entry.responseBytes.copyOf()
        if (copy.size >= 2) {
            copy[0] = ((incomingTransactionId ushr 8) and 0xFF).toByte()
            copy[1] = (incomingTransactionId and 0xFF).toByte()
        }
        return copy
    }

    /**
     * Caches [responseBytes] if eligible (NOERROR or NXDOMAIN, TC=0, parseable TTL) AND
     * [expectedGeneration] still matches the cache's current generation.
     */
    fun put(
        key: DnsCacheKey,
        responseBytes: ByteArray,
        expectedGeneration: Long,
    ): Boolean {
        if (responseBytes.size < 12) return false
        if (DnsPacketParser.isTruncatedResponse(responseBytes)) return false

        val rcode = DnsPacketParser.getResponseRcode(responseBytes)
        if (rcode != DnsPacketParser.RCODE_NOERROR && rcode != DnsPacketParser.RCODE_NXDOMAIN) {
            return false
        }

        val anCount = ((responseBytes[6].toInt() and 0xFF) shl 8) or (responseBytes[7].toInt() and 0xFF)
        val isNegative = (rcode == DnsPacketParser.RCODE_NXDOMAIN) || (rcode == DnsPacketParser.RCODE_NOERROR && anCount == 0)

        val parsedMinTtl = DnsPacketParser.extractMinTtlSeconds(responseBytes)
        if (parsedMinTtl == 0) return false // Respect RFC 1035/2181 TTL=0 ("do not cache")
        val effectiveTtlSec = if (isNegative) {
            val base = parsedMinTtl ?: negativeTtlSeconds
            base.coerceIn(ttlMinSeconds, minOf(negativeTtlSeconds, MAX_SERVED_LIFETIME_SEC))
        } else {
            val raw = parsedMinTtl ?: return false // Unparseable positive answer -> do not cache
            raw.coerceIn(ttlMinSeconds, minOf(ttlMaxSeconds, MAX_SERVED_LIFETIME_SEC))
        }

        val expiresAt = nowElapsedMs() + effectiveTtlSec * 1000L
        synchronized(lock) {
            if (generation.get() != expectedGeneration) return false
            map[key] = Entry(responseBytes.copyOf(), expiresAt)
        }
        return true
    }

    companion object {
        const val MAX_SERVED_LIFETIME_SEC = 60

        fun buildKey(
            query: ParsedDnsPacket,
            rawDnsQuery: ByteArray,
            edns: ParsedEdnsInfo,
        ): DnsCacheKey {
            val flags = ((rawDnsQuery[2].toInt() and 0xFF) shl 8) or (rawDnsQuery[3].toInt() and 0xFF)
            val rd = (flags and 0x0100) != 0
            val cd = (flags and 0x0010) != 0
            return DnsCacheKey(
                qnameLower = query.domain.lowercase(Locale.ROOT),
                qtype = query.queryType,
                qclass = query.queryClass,
                rd = rd,
                cd = cd,
                hasEdns = edns.hasEdns,
            )
        }
    }
}
