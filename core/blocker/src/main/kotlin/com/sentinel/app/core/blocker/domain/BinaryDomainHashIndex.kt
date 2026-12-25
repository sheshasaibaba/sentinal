package com.sentinel.app.core.blocker.domain

import android.content.Context
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.LongBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest

/**
 * Zero-heap read-only sorted 64-bit hash table for large domain blocklists (e.g., 937k+ adult
 * domains). Memory-mapped directly from an uncompressed APK asset (`adult_domains_v1.bin`) so
 * JVM heap impact is ~0 KB, load time is < 5 ms, and lookup is O(labels * log2(N)).
 *
 * Binary format (Big-Endian):
 * - Bytes 0..3:  ASCII "SNTL"
 * - Bytes 4..7:  uint32 version = 1
 * - Bytes 8..11: uint32 entry count N
 * - Bytes 12..:  N sorted unsigned 64-bit hashes (first 8 bytes of SHA-256 of normalized UTF-8 domain)
 */
class BinaryDomainHashIndex private constructor(
    private val lookupLong: (Int) -> Long,
    val size: Int,
) {
    /**
     * Checks whether [normalizedHost] or any of its parent domain suffixes is present in the index.
     * Caller must pass a normalized, lowercase, dot-trimmed ASCII/punycode host.
     */
    fun containsDomainOrSuffix(normalizedHost: String): Boolean {
        if (size <= 0 || normalizedHost.isEmpty()) return false
        val stripped = normalizedHost.removePrefix("www.")
        if (stripped.isEmpty()) return false

        if (containsHash(hash64(stripped))) return true

        var dotIdx = stripped.indexOf('.')
        while (dotIdx != -1 && dotIdx + 1 < stripped.length) {
            val suffix = stripped.substring(dotIdx + 1)
            if (suffix.indexOf('.') != -1 && containsHash(hash64(suffix))) {
                return true
            }
            dotIdx = stripped.indexOf('.', dotIdx + 1)
        }
        return false
    }

    private fun containsHash(target: Long): Boolean {
        var low = 0
        var high = size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val midVal = lookupLong(mid)
            val cmp = java.lang.Long.compareUnsigned(midVal, target)
            when {
                cmp < 0 -> low = mid + 1
                cmp > 0 -> high = mid - 1
                else -> return true
            }
        }
        return false
    }

    companion object {
        const val DEFAULT_ASSET_NAME = "adult_domains_v1.bin"
        private const val MAGIC = 0x534E544C // "SNTL"
        private const val SUPPORTED_VERSION = 1
        private const val HEADER_BYTES = 12

        @Volatile
        private var cachedAdultIndex: BinaryDomainHashIndex? = null

        private val sha256ThreadLocal = ThreadLocal.withInitial {
            MessageDigest.getInstance("SHA-256")
        }

        fun hash64(normalizedDomain: String): Long {
            val md = sha256ThreadLocal.get()!!
            md.reset()
            val digest = md.digest(normalizedDomain.toByteArray(Charsets.UTF_8))
            return ((digest[0].toLong() and 0xFFL) shl 56) or
                ((digest[1].toLong() and 0xFFL) shl 48) or
                ((digest[2].toLong() and 0xFFL) shl 40) or
                ((digest[3].toLong() and 0xFFL) shl 32) or
                ((digest[4].toLong() and 0xFFL) shl 24) or
                ((digest[5].toLong() and 0xFFL) shl 16) or
                ((digest[6].toLong() and 0xFFL) shl 8) or
                (digest[7].toLong() and 0xFFL)
        }

        /**
         * Memory-maps [assetName] directly from the APK (requires uncompressed `.bin` asset via
         * `androidResources { noCompress += "bin" }`). Caches the process-wide read-only index.
         */
        fun loadFromAssets(
            context: Context,
            assetName: String = DEFAULT_ASSET_NAME,
        ): BinaryDomainHashIndex? {
            cachedAdultIndex?.let { return it }
            return synchronized(this) {
                cachedAdultIndex?.let { return@synchronized it }
                val loaded = runCatching {
                    context.applicationContext.assets.openFd(assetName).use { afd ->
                        FileInputStream(afd.fileDescriptor).use { fis ->
                            val mapped = fis.channel.map(
                                FileChannel.MapMode.READ_ONLY,
                                afd.startOffset,
                                afd.declaredLength,
                            )
                            fromByteBuffer(mapped)
                        }
                    }
                }.getOrNull()
                if (loaded != null) {
                    cachedAdultIndex = loaded
                }
                loaded
            }
        }

        fun fromByteBuffer(buffer: ByteBuffer): BinaryDomainHashIndex? {
            if (buffer.remaining() < HEADER_BYTES) return null
            val slice = buffer.slice().order(ByteOrder.BIG_ENDIAN)
            val magic = slice.int
            val version = slice.int
            val count = slice.int
            if (magic != MAGIC || version != SUPPORTED_VERSION || count < 0) return null
            val expectedBytes = count.toLong() * 8L
            if (slice.remaining().toLong() < expectedBytes) return null
            val longs: LongBuffer = slice.asLongBuffer()
            return BinaryDomainHashIndex(
                lookupLong = { idx -> longs.get(idx) },
                size = count,
            )
        }

        /** Builds an in-memory index for JVM unit tests. */
        fun fromDomains(domains: Collection<String>): BinaryDomainHashIndex {
            val sorted = domains
                .asSequence()
                .map { DomainMatcher.normalize(it).removePrefix("www.") }
                .filter { it.isNotEmpty() && it.contains('.') }
                .map { hash64(it) }
                .distinct()
                .toList()
                .sortedWith { a, b -> java.lang.Long.compareUnsigned(a, b) }
                .toLongArray()
            return BinaryDomainHashIndex(
                lookupLong = { idx -> sorted[idx] },
                size = sorted.size,
            )
        }
    }
}
