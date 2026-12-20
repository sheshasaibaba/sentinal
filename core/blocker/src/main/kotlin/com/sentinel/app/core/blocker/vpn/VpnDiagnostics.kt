package com.sentinel.app.core.blocker.vpn

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Privacy-safe, zero-PII counters and fixed-bucket latency histogram for FocusVpnService.
 * Never stores or logs domain names, IPs, passwords, or user content.
 * Emitted to logcat (tag FocusDiag) ONLY when ApplicationInfo.FLAG_DEBUGGABLE is set at runtime.
 */
class VpnDiagnostics {
    val udp53Queries = AtomicLong(0L)
    val blockedSinkholes = AtomicLong(0L)
    val cacheHits = AtomicLong(0L)
    val cacheMisses = AtomicLong(0L)
    val servFailSent = AtomicLong(0L)

    val tcp853SynCount = AtomicLong(0L)
    val tcp853RstSent = AtomicLong(0L)
    val tcp53SynCount = AtomicLong(0L)
    val tcp53RstSent = AtomicLong(0L)
    val otherTcpRstSent = AtomicLong(0L)
    val otherDropped = AtomicLong(0L)

    val upstreamQueries = AtomicLong(0L)
    val upstreamAttempts = AtomicLong(0L)
    val publicFallbackAttempts = AtomicLong(0L)
    val upstreamTimeouts = AtomicLong(0L)
    val tc1FromUpstream = AtomicLong(0L)
    val tc1TcpRetries = AtomicLong(0L)
    val tc1TcpRetrySuccess = AtomicLong(0L)
    val oversizeTruncatedSent = AtomicLong(0L)
    val oversizeWriteBlocked = AtomicLong(0L)

    val networkChanges = AtomicLong(0L)
    val setUnderlyingErrors = AtomicLong(0L)
    val callbackFallbacks = AtomicLong(0L)
    val defaultCallbackReturnedVpn = AtomicLong(0L)

    // Fixed latency histogram buckets (ms): <25, <100, <300, <1000, >=1000
    private val latLt25 = AtomicLong(0L)
    private val latLt100 = AtomicLong(0L)
    private val latLt300 = AtomicLong(0L)
    private val latLt1000 = AtomicLong(0L)
    private val latGe1000 = AtomicLong(0L)
    private val maxLatencyMs = AtomicLong(0L)

    // Bounded map of numeric "p<proto>:<dstPort>" -> count for non-UDP-53 packets
    private val nonUdp53Counts = ConcurrentHashMap<String, AtomicLong>()

    fun recordNonUdp53(protocol: Int, destPort: Int) {
        if (nonUdp53Counts.size < 64) {
            val key = "p$protocol:$destPort"
            nonUdp53Counts.computeIfAbsent(key) { AtomicLong(0L) }.incrementAndGet()
        }
    }

    fun recordForwardLatencyMs(elapsedMs: Long) {
        val safe = elapsedMs.coerceAtLeast(0L)
        when {
            safe < 25L -> latLt25.incrementAndGet()
            safe < 100L -> latLt100.incrementAndGet()
            safe < 300L -> latLt300.incrementAndGet()
            safe < 1000L -> latLt1000.incrementAndGet()
            else -> latGe1000.incrementAndGet()
        }
        var currentMax = maxLatencyMs.get()
        while (safe > currentMax && !maxLatencyMs.compareAndSet(currentMax, safe)) {
            currentMax = maxLatencyMs.get()
        }
    }

    fun formatSnapshot(): String {
        val nonUdpSummary = nonUdp53Counts.entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value.get()}" }
            .ifEmpty { "none" }
        return buildString {
            append("udp53=").append(udp53Queries.get())
            append(" blocked=").append(blockedSinkholes.get())
            append(" cacheH/M=").append(cacheHits.get()).append('/').append(cacheMisses.get())
            append(" servfail=").append(servFailSent.get())
            append(" tcp853Syn/Rst=").append(tcp853SynCount.get()).append('/').append(tcp853RstSent.get())
            append(" tcp53Syn/Rst=").append(tcp53SynCount.get()).append('/').append(tcp53RstSent.get())
            append(" otherTcpRst=").append(otherTcpRstSent.get())
            append(" otherDrop=").append(otherDropped.get())
            append(" upQ/Att/PubFb/TO=").append(upstreamQueries.get()).append('/')
                .append(upstreamAttempts.get()).append('/')
                .append(publicFallbackAttempts.get()).append('/')
                .append(upstreamTimeouts.get())
            append(" tc1/tcpTry/tcpOk=").append(tc1FromUpstream.get()).append('/')
                .append(tc1TcpRetries.get()).append('/').append(tc1TcpRetrySuccess.get())
            append(" truncSent=").append(oversizeTruncatedSent.get())
            append(" netChg/undErr/fb=").append(networkChanges.get()).append('/')
                .append(setUnderlyingErrors.get()).append('/').append(callbackFallbacks.get())
            append(" defCbVpn=").append(defaultCallbackReturnedVpn.get())
            append(" latMs[<25,<100,<300,<1s,>=1s,max]=[")
                .append(latLt25.get()).append(',')
                .append(latLt100.get()).append(',')
                .append(latLt300.get()).append(',')
                .append(latLt1000.get()).append(',')
                .append(latGe1000.get()).append(',')
                .append(maxLatencyMs.get()).append(']')
            append(" nonUdp53={").append(nonUdpSummary).append('}')
        }
    }

    companion object {
        const val LOG_TAG = "FocusDiag"
    }
}
