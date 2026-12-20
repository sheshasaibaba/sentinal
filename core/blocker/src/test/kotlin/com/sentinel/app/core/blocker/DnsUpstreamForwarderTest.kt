package com.sentinel.app.core.blocker

import com.sentinel.app.core.blocker.dns.AndroidSocketDnsTransport
import com.sentinel.app.core.blocker.dns.DnsPacketParser
import com.sentinel.app.core.blocker.dns.DnsTuning
import com.sentinel.app.core.blocker.dns.DnsUpstreamForwarder
import com.sentinel.app.core.blocker.dns.DnsUpstreamTransport
import com.sentinel.app.core.blocker.dns.ParsedDnsPacket
import com.sentinel.app.core.blocker.vpn.UpstreamSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

class DnsUpstreamForwarderTest {

    @Test
    fun `semaphore cap is never exceeded under 100 parallel queries`() = runTest {
        val activeCount = AtomicInteger(0)
        val maxActiveObserved = AtomicInteger(0)
        val tuning = DnsTuning(maxConcurrentForwards = 8, maxQueueWaitMs = 2000L, totalQueryDeadlineMs = 5000L)

        val transport = object : DnsUpstreamTransport<String> {
            override suspend fun sendUdp(
                network: String,
                server: InetAddress,
                payload: ByteArray,
                timeoutMs: Int,
                maxReceiveBytes: Int,
            ): ByteArray {
                val cur = activeCount.incrementAndGet()
                var max = maxActiveObserved.get()
                while (cur > max && !maxActiveObserved.compareAndSet(max, cur)) max = maxActiveObserved.get()
                delay(20L)
                activeCount.decrementAndGet()
                return buildValidDnsResponse(payload)
            }

            override suspend fun sendTcp(
                network: String,
                server: InetAddress,
                payload: ByteArray,
                connectTimeoutMs: Int,
                readTimeoutMs: Int,
            ): ByteArray? = null
        }

        val snapshot = UpstreamSnapshot("wifi0", listOf(InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1))), 1L)
        val forwarder = DnsUpstreamForwarder(transport, { snapshot }, tuning = tuning)

        val jobs = (1..100).map { id ->
            async {
                val (query, dnsBytes) = makeQuery("example.com", txId = id)
                forwarder.forward(query, dnsBytes, 1472)
            }
        }
        val results = jobs.awaitAll()
        assertTrue(results.all { it != null })
        assertTrue(maxActiveObserved.get() <= 8, "Observed ${maxActiveObserved.get()} > 8")
    }

    @Test
    fun `returns null immediately when offline and rejects wrong-ID or garbage responses`() = runTest {
        val calls = AtomicInteger(0)
        val transport = object : DnsUpstreamTransport<String> {
            override suspend fun sendUdp(
                network: String,
                server: InetAddress,
                payload: ByteArray,
                timeoutMs: Int,
                maxReceiveBytes: Int,
            ): ByteArray {
                calls.incrementAndGet()
                // Return garbage / mismatched TXID
                return byteArrayOf(0x99.toByte(), 0x99.toByte(), 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 0, 0, 0, 0, 0)
            }

            override suspend fun sendTcp(
                network: String,
                server: InetAddress,
                payload: ByteArray,
                connectTimeoutMs: Int,
                readTimeoutMs: Int,
            ): ByteArray? = null
        }

        val (query, dnsBytes) = makeQuery("example.com", txId = 0x1234)

        // Offline -> immediate null without calling transport
        val offlineForwarder = DnsUpstreamForwarder(
            transport,
            { UpstreamSnapshot<String>(null, emptyList(), 1L) },
        )
        assertNull(offlineForwarder.forward(query, dnsBytes, 1472))
        assertEquals(0, calls.get())

        // Wrong ID / garbage -> rejected and returns null (caller sends SERVFAIL)
        val onlineForwarder = DnsUpstreamForwarder(
            transport,
            {
                UpstreamSnapshot(
                    "wifi0",
                    listOf(
                        InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 1)),
                        InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 2)),
                    ),
                    1L,
                )
            },
        )
        assertNull(onlineForwarder.forward(query, dnsBytes, 1472))
        assertEquals(2, calls.get()) // maxServerAttempts = 2 across configured network DNS servers
    }

    @Test
    fun `TC=1 upstream response triggers one TCP retry and delivers full response if within limit`() = runTest {
        val tcpCalls = AtomicInteger(0)
        val (query, dnsBytes) = makeQuery("example.com", txId = 0x5555)
        val truncatedUdp = buildValidDnsResponse(dnsBytes, setTc = true)
        val fullTcp = buildValidDnsResponse(dnsBytes, setTc = false)

        val transport = object : DnsUpstreamTransport<String> {
            override suspend fun sendUdp(
                network: String,
                server: InetAddress,
                payload: ByteArray,
                timeoutMs: Int,
                maxReceiveBytes: Int,
            ): ByteArray = truncatedUdp

            override suspend fun sendTcp(
                network: String,
                server: InetAddress,
                payload: ByteArray,
                connectTimeoutMs: Int,
                readTimeoutMs: Int,
            ): ByteArray {
                tcpCalls.incrementAndGet()
                return fullTcp
            }
        }

        val forwarder = DnsUpstreamForwarder(
            transport,
            { UpstreamSnapshot("wifi0", listOf(InetAddress.getByAddress(byteArrayOf(1, 1, 1, 1))), 1L) },
        )
        val res = forwarder.forward(query, dnsBytes, 1472)
        assertNotNull(res)
        assertEquals(1, tcpCalls.get())
        assertArrayEquals(fullTcp, res)
    }

    @Test
    fun `TCP DNS 2-byte length framing handles partial chunked reads`() {
        val (_, dnsBytes) = makeQuery("example.com", txId = 0x7777)
        val framed = AndroidSocketDnsTransport.frameTcpDnsMessage(dnsBytes)
        assertEquals(dnsBytes.size + 2, framed.size)

        // Wrap in an InputStream that yields only 1 byte per read() call to prove readFully works
        val trickleStream = object : InputStream() {
            private val backing = ByteArrayInputStream(framed)
            override fun read(): Int = backing.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val single = backing.read()
                if (single == -1) return -1
                b[off] = single.toByte()
                return 1
            }
        }
        val decoded = AndroidSocketDnsTransport.readFramedTcpDnsMessage(trickleStream)
        assertNotNull(decoded)
        assertArrayEquals(dnsBytes, decoded)
    }

    private fun makeQuery(domain: String, txId: Int): Pair<ParsedDnsPacket, ByteArray> {
        val qname = ByteArrayOutputStream()
        for (label in domain.split(".")) {
            qname.write(label.length)
            qname.write(label.toByteArray(Charsets.US_ASCII))
        }
        qname.write(0)
        val qBytes = qname.toByteArray()
        val dns = ByteArray(12 + qBytes.size + 4)
        ByteBuffer.wrap(dns).putShort(txId.toShort()).putShort(0x0100).putShort(1).putShort(0).putShort(0).putShort(0)
            .put(qBytes).putShort(1).putShort(1)
        val parsed = ParsedDnsPacket(
            transactionId = txId,
            domain = domain,
            queryType = 1,
            queryClass = 1,
            ipHeaderLength = 20,
            sourceIp = byteArrayOf(10, 0, 0, 1),
            destIp = byteArrayOf(10, 0, 0, 2),
            sourcePort = 40000,
            destPort = 53,
            dnsPayloadOffset = 28,
            dnsPayloadLength = dns.size,
            questionEndOffset = 28 + dns.size,
        )
        return Pair(parsed, dns)
    }

    private fun buildValidDnsResponse(queryDns: ByteArray, setTc: Boolean = false): ByteArray {
        val out = queryDns.copyOf()
        val flags = if (setTc) 0x8380 else 0x8180
        out[2] = ((flags ushr 8) and 0xFF).toByte()
        out[3] = (flags and 0xFF).toByte()
        return out
    }
}
