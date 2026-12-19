package com.androidblocker.serious.core.blocker

import com.androidblocker.serious.core.blocker.dns.DnsPacketParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class DnsPacketParserTest {

    @Test
    fun `parses valid IPv4 UDP DNS A query and builds 0_0_0_0 sinkhole response`() {
        val packet = buildIpv4UdpDnsQueryPacket(
            domain = "old.reddit.com",
            transactionId = 0x1A2B,
            queryType = DnsPacketParser.TYPE_A,
            sourcePort = 54321,
        )

        val parsed = DnsPacketParser.parseIpv4UdpDnsQuery(packet)
        assertNotNull(parsed)
        parsed!!
        assertEquals("old.reddit.com", parsed.domain)
        assertEquals(0x1A2B, parsed.transactionId)
        assertEquals(DnsPacketParser.TYPE_A, parsed.queryType)
        assertEquals(54321, parsed.sourcePort)
        assertEquals(53, parsed.destPort)

        val sinkhole = DnsPacketParser.buildSinkholeResponse(packet, parsed)
        assertEquals(0, referenceIpv4ChecksumVerify(sinkhole, 20))
        assertEquals(0, referenceTransportChecksumVerify(sinkhole, 17, 20, sinkhole.size - 20))

        // Verify swapped IPv4 source/dest
        assertEquals(10, sinkhole[12].toInt() and 0xFF)
        assertEquals(2, sinkhole[15].toInt() and 0xFF)
        assertEquals(10, sinkhole[16].toInt() and 0xFF)
        assertEquals(1, sinkhole[19].toInt() and 0xFF)

        val respSrcPort = readU16(sinkhole, 20)
        val respDstPort = readU16(sinkhole, 22)
        assertEquals(53, respSrcPort)
        assertEquals(54321, respDstPort)

        val dnsOffset = 28
        assertEquals(0x8180, readU16(sinkhole, dnsOffset + 2))
        assertEquals(1, readU16(sinkhole, dnsOffset + 6))

        val tail = sinkhole.copyOfRange(sinkhole.size - 4, sinkhole.size)
        assertEquals(listOf<Byte>(0, 0, 0, 0), tail.toList())
    }

    @Test
    fun `builds NXDOMAIN response for AAAA queries`() {
        val packet = buildIpv4UdpDnsQueryPacket(
            domain = "www.reddit.com",
            transactionId = 0x2233,
            queryType = DnsPacketParser.TYPE_AAAA,
        )
        val parsed = DnsPacketParser.parseIpv4UdpDnsQuery(packet)!!
        val sinkhole = DnsPacketParser.buildSinkholeResponse(packet, parsed)

        val dnsOffset = 28
        assertEquals(0x8183, readU16(sinkhole, dnsOffset + 2))
        assertEquals(0, readU16(sinkhole, dnsOffset + 6))
    }

    @Test
    fun `safely rejects truncated, non-UDP, and non-port-53 packets`() {
        assertNull(DnsPacketParser.parseIpv4UdpDnsQuery(ByteArray(10)))

        val nonPort53 = buildIpv4UdpDnsQueryPacket("reddit.com", destPort = 5353)
        assertNull(DnsPacketParser.parseIpv4UdpDnsQuery(nonPort53))

        val tcpPacket = buildIpv4UdpDnsQueryPacket("reddit.com").also { it[9] = 6 }
        assertNull(DnsPacketParser.parseIpv4UdpDnsQuery(tcpPacket))
    }

    @Test
    fun `TCP RST handles SYN, ACK, data segment, incoming RST, IHL gt 5, and TCP options with valid checksums`() {
        // 1. Incoming SYN (no ACK) with IHL=6 (24B IP header) and 24B TCP header (4B options)
        val synPacket = buildIpv4TcpPacket(
            srcPort = 45678,
            dstPort = 853,
            seqNum = 1000L,
            ackNum = 0L,
            flags = DnsPacketParser.TCP_FLAG_SYN,
            ipHeaderLen = 24,
            tcpHeaderLen = 24,
            payload = ByteArray(0),
        )
        val parsedSyn = DnsPacketParser.parseIpv4Tcp(synPacket)
        assertNotNull(parsedSyn)
        parsedSyn!!
        assertEquals(45678, parsedSyn.sourcePort)
        assertEquals(853, parsedSyn.destPort)
        assertTrue(parsedSyn.isSyn)
        assertFalse(parsedSyn.isAck)

        val rstForSyn = DnsPacketParser.buildTcpRstResponse(parsedSyn)!!
        assertEquals(40, rstForSyn.size)
        assertEquals(0, referenceIpv4ChecksumVerify(rstForSyn, 20))
        assertEquals(0, referenceTransportChecksumVerify(rstForSyn, 6, 20, 20))
        assertEquals(853, readU16(rstForSyn, 20))
        assertEquals(45678, readU16(rstForSyn, 22))
        assertEquals(0L, readU32(rstForSyn, 24))      // seq = 0
        assertEquals(1001L, readU32(rstForSyn, 28))   // ack = seq + 1
        assertEquals(DnsPacketParser.TCP_FLAG_RST or DnsPacketParser.TCP_FLAG_ACK, rstForSyn[33].toInt() and 0xFF)

        // 2. Incoming ACK segment -> RST (no ACK), seq = incoming.ackNum
        val ackPacket = buildIpv4TcpPacket(
            srcPort = 51000,
            dstPort = 53,
            seqNum = 5000L,
            ackNum = 9999L,
            flags = DnsPacketParser.TCP_FLAG_ACK,
        )
        val parsedAck = DnsPacketParser.parseIpv4Tcp(ackPacket)!!
        val rstForAck = DnsPacketParser.buildTcpRstResponse(parsedAck)!!
        assertEquals(0, referenceIpv4ChecksumVerify(rstForAck, 20))
        assertEquals(0, referenceTransportChecksumVerify(rstForAck, 6, 20, 20))
        assertEquals(9999L, readU32(rstForAck, 24))   // seq = incoming ack
        assertEquals(0L, readU32(rstForAck, 28))      // ack = 0
        assertEquals(DnsPacketParser.TCP_FLAG_RST, rstForAck[33].toInt() and 0xFF)

        // 3. Incoming non-ACK data segment -> RST|ACK, ack = seq + payloadLen
        val dataPacket = buildIpv4TcpPacket(
            srcPort = 51001,
            dstPort = 53,
            seqNum = 200L,
            ackNum = 0L,
            flags = 0,
            payload = byteArrayOf(1, 2, 3, 4, 5),
        )
        val parsedData = DnsPacketParser.parseIpv4Tcp(dataPacket)!!
        assertEquals(5, parsedData.payloadLength)
        val rstForData = DnsPacketParser.buildTcpRstResponse(parsedData)!!
        assertEquals(205L, readU32(rstForData, 28))
        assertEquals(DnsPacketParser.TCP_FLAG_RST or DnsPacketParser.TCP_FLAG_ACK, rstForData[33].toInt() and 0xFF)

        // 4. Incoming RST -> ignored (returns null)
        val incomingRst = buildIpv4TcpPacket(
            srcPort = 51002,
            dstPort = 853,
            seqNum = 1L,
            ackNum = 0L,
            flags = DnsPacketParser.TCP_FLAG_RST,
        )
        val parsedRst = DnsPacketParser.parseIpv4Tcp(incomingRst)!!
        assertNull(DnsPacketParser.buildTcpRstResponse(parsedRst))
    }

    @Test
    fun `SERVFAIL and truncated reply builders preserve ID, RD, question, and valid checksums`() {
        val packet = buildIpv4UdpDnsQueryPacket("example.com", transactionId = 0xBEEF)
        val parsed = DnsPacketParser.parseIpv4UdpDnsQuery(packet)!!

        val servFail = DnsPacketParser.buildServFailResponse(packet, parsed)
        assertEquals(0, referenceIpv4ChecksumVerify(servFail, 20))
        assertEquals(0, referenceTransportChecksumVerify(servFail, 17, 20, servFail.size - 20))
        assertEquals(0xBEEF, readU16(servFail, 28))
        val sfFlags = readU16(servFail, 30)
        assertEquals(2, sfFlags and 0x0F)            // RCODE = SERVFAIL
        assertTrue((sfFlags and 0x8000) != 0)        // QR = 1
        assertTrue((sfFlags and 0x0100) != 0)        // RD = 1
        assertEquals(1, readU16(servFail, 32))       // QDCOUNT = 1
        assertEquals(0, readU16(servFail, 34))       // ANCOUNT = 0

        val truncated = DnsPacketParser.buildTruncatedResponse(packet, parsed)
        assertEquals(0, referenceIpv4ChecksumVerify(truncated, 20))
        assertEquals(0, referenceTransportChecksumVerify(truncated, 17, 20, truncated.size - 20))
        val tcFlags = readU16(truncated, 30)
        assertEquals(0, tcFlags and 0x0F)            // RCODE = NOERROR
        assertTrue((tcFlags and 0x0200) != 0)        // TC = 1
        assertEquals(1, readU16(truncated, 32))
        assertEquals(0, readU16(truncated, 34))
    }

    @Test
    fun `EDNS parsing clamps forwarded copy to 1232 without mutating original and handles malformed OPT`() {
        // No OPT -> 512
        val plainPacket = buildIpv4UdpDnsQueryPacket("example.com")
        val plainParsed = DnsPacketParser.parseIpv4UdpDnsQuery(plainPacket)!!
        val plainDns = plainPacket.copyOfRange(plainParsed.dnsPayloadOffset, plainParsed.dnsPayloadOffset + plainParsed.dnsPayloadLength)
        val noOpt = DnsPacketParser.parseEdnsFromDnsQuery(plainDns)
        assertFalse(noOpt.hasEdns)
        assertEquals(512, noOpt.clientUdpSize)
        assertTrue(noOpt.isCacheEligibleQuery)

        // OPT 4096 -> clamped to 1232 in copy, original untouched
        val ednsDns = buildDnsQueryWithOpt("example.com", udpSize = 4096, doBit = false)
        val ednsInfo = DnsPacketParser.parseEdnsFromDnsQuery(ednsDns)
        assertTrue(ednsInfo.hasEdns)
        assertEquals(4096, ednsInfo.clientUdpSize)
        assertTrue(ednsInfo.isCacheEligibleQuery)

        val clamped = DnsPacketParser.clampEdnsUdpSizeCopy(ednsDns, ednsInfo, 1232)
        assertEquals(4096, readU16(ednsDns, ednsInfo.optUdpSizeOffsetInDns)) // original untouched
        assertEquals(1232, readU16(clamped, ednsInfo.optUdpSizeOffsetInDns)) // forwarded copy clamped

        // Malformed OPT (truncated) -> falls back to 512, does not crash
        val truncatedOpt = ednsDns.copyOf(ednsDns.size - 4)
        val malformed = DnsPacketParser.parseEdnsFromDnsQuery(truncatedOpt)
        assertEquals(512, malformed.clientUdpSize)
        assertFalse(malformed.isCacheEligibleQuery)
    }

    @Test
    fun `TTL walker handles compressed names, multiple RRs, truncated input, and pointer loops`() {
        val resp = buildDnsResponseWithTwoAnswers("example.com", ttl1 = 120, ttl2 = 45)
        assertEquals(45, DnsPacketParser.extractMinTtlSeconds(resp))

        // Truncated response -> null
        assertNull(DnsPacketParser.extractMinTtlSeconds(resp.copyOf(resp.size - 6)))

        // Self-referencing compression pointer loop (0xC00C at offset 12) -> null
        val loopResp = resp.copyOf()
        loopResp[12] = 0xC0.toByte()
        loopResp[13] = 0x0C.toByte()
        assertNull(DnsPacketParser.extractMinTtlSeconds(loopResp))
    }

    // --- Independent reference RFC 791/768/9293 checksum verifiers (must sum to 0 on valid packet) ---

    private fun referenceIpv4ChecksumVerify(pkt: ByteArray, headerLen: Int): Int {
        var sum = 0
        for (i in 0 until headerLen step 2) {
            sum += readU16(pkt, i)
        }
        while ((sum ushr 16) != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum.inv() and 0xFFFF
    }

    private fun referenceTransportChecksumVerify(pkt: ByteArray, proto: Int, offset: Int, len: Int): Int {
        var sum = readU16(pkt, 12) + readU16(pkt, 14) + readU16(pkt, 16) + readU16(pkt, 18) + proto + len
        var i = offset
        val end = offset + len
        while (i + 1 < end) {
            sum += readU16(pkt, i)
            i += 2
        }
        if (i < end) sum += (pkt[i].toInt() and 0xFF) shl 8
        while ((sum ushr 16) != 0) sum = (sum and 0xFFFF) + (sum ushr 16)
        return sum.inv() and 0xFFFF
    }

    private fun buildIpv4TcpPacket(
        srcPort: Int,
        dstPort: Int,
        seqNum: Long,
        ackNum: Long,
        flags: Int,
        ipHeaderLen: Int = 20,
        tcpHeaderLen: Int = 20,
        payload: ByteArray = ByteArray(0),
    ): ByteArray {
        val totalLen = ipHeaderLen + tcpHeaderLen + payload.size
        val pkt = ByteArray(totalLen)
        pkt[0] = ((4 shl 4) or (ipHeaderLen / 4)).toByte()
        pkt[2] = ((totalLen ushr 8) and 0xFF).toByte()
        pkt[3] = (totalLen and 0xFF).toByte()
        pkt[8] = 64
        pkt[9] = 6 // TCP
        pkt[12] = 10; pkt[13] = 0; pkt[14] = 0; pkt[15] = 1
        pkt[16] = 10; pkt[17] = 0; pkt[18] = 0; pkt[19] = 2

        val t = ipHeaderLen
        pkt[t] = ((srcPort ushr 8) and 0xFF).toByte()
        pkt[t + 1] = (srcPort and 0xFF).toByte()
        pkt[t + 2] = ((dstPort ushr 8) and 0xFF).toByte()
        pkt[t + 3] = (dstPort and 0xFF).toByte()
        ByteBuffer.wrap(pkt, t + 4, 8).putInt(seqNum.toInt()).putInt(ackNum.toInt())
        pkt[t + 12] = ((tcpHeaderLen / 4) shl 4).toByte()
        pkt[t + 13] = flags.toByte()
        System.arraycopy(payload, 0, pkt, t + tcpHeaderLen, payload.size)
        return pkt
    }

    private fun buildDnsQueryWithOpt(domain: String, udpSize: Int, doBit: Boolean): ByteArray {
        val qname = encodeQName(domain)
        val out = ByteArrayOutputStream()
        val hdr = ByteArray(12)
        ByteBuffer.wrap(hdr).putShort(0x1111).putShort(0x0100).putShort(1).putShort(0).putShort(0).putShort(1)
        out.write(hdr)
        out.write(qname)
        out.write(byteArrayOf(0, 1, 0, 1)) // TYPE A, CLASS IN
        // OPT RR: root(0), TYPE 41, CLASS udpSize, TTL (DO bit), RDLEN 0
        out.write(0)
        val optFixed = ByteArray(10)
        ByteBuffer.wrap(optFixed)
            .putShort(41)
            .putShort(udpSize.toShort())
            .putInt(if (doBit) 0x8000 else 0)
            .putShort(0)
        out.write(optFixed)
        return out.toByteArray()
    }

    private fun buildDnsResponseWithTwoAnswers(domain: String, ttl1: Int, ttl2: Int): ByteArray {
        val qname = encodeQName(domain)
        val out = ByteArrayOutputStream()
        val hdr = ByteArray(12)
        ByteBuffer.wrap(hdr).putShort(0x2222).putShort(0x8180.toShort()).putShort(1).putShort(2).putShort(0).putShort(0)
        out.write(hdr)
        out.write(qname)
        out.write(byteArrayOf(0, 1, 0, 1))
        for (ttl in listOf(ttl1, ttl2)) {
            val rr = ByteArray(16)
            ByteBuffer.wrap(rr)
                .putShort(0xC00C.toShort())
                .putShort(1)
                .putShort(1)
                .putInt(ttl)
                .putShort(4)
                .put(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
            out.write(rr)
        }
        return out.toByteArray()
    }

    private fun encodeQName(domain: String): ByteArray {
        val qname = ByteArrayOutputStream()
        for (label in domain.split(".")) {
            qname.write(label.length)
            qname.write(label.toByteArray(Charsets.US_ASCII))
        }
        qname.write(0)
        return qname.toByteArray()
    }

    private fun buildIpv4UdpDnsQueryPacket(
        domain: String,
        transactionId: Int = 0x1234,
        queryType: Int = DnsPacketParser.TYPE_A,
        sourcePort: Int = 40000,
        destPort: Int = 53,
    ): ByteArray {
        val qnameBytes = encodeQName(domain)
        val dnsPayload = ByteArray(12 + qnameBytes.size + 4)
        val dnsBuf = ByteBuffer.wrap(dnsPayload)
        dnsBuf.putShort(transactionId.toShort())
        dnsBuf.putShort(0x0100)
        dnsBuf.putShort(1)
        dnsBuf.putShort(0)
        dnsBuf.putShort(0)
        dnsBuf.putShort(0)
        dnsBuf.put(qnameBytes)
        dnsBuf.putShort(queryType.toShort())
        dnsBuf.putShort(1)

        val udpLen = 8 + dnsPayload.size
        val totalLen = 20 + udpLen
        val packet = ByteArray(totalLen)
        packet[0] = 0x45
        packet[2] = ((totalLen ushr 8) and 0xFF).toByte()
        packet[3] = (totalLen and 0xFF).toByte()
        packet[8] = 64
        packet[9] = 17
        packet[12] = 10; packet[13] = 0; packet[14] = 0; packet[15] = 1
        packet[16] = 10; packet[17] = 0; packet[18] = 0; packet[19] = 2

        packet[20] = ((sourcePort ushr 8) and 0xFF).toByte()
        packet[21] = (sourcePort and 0xFF).toByte()
        packet[22] = ((destPort ushr 8) and 0xFF).toByte()
        packet[23] = (destPort and 0xFF).toByte()
        packet[24] = ((udpLen ushr 8) and 0xFF).toByte()
        packet[25] = (udpLen and 0xFF).toByte()

        System.arraycopy(dnsPayload, 0, packet, 28, dnsPayload.size)
        return packet
    }

    private fun readU16(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readU32(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
