package com.sentinel.app.core.blocker.dns

import java.util.Locale

import java.nio.ByteBuffer

/**
 * Parsed IPv4 + UDP + DNS query packet with bounded-buffer safety.
 */
data class ParsedDnsPacket(
    val transactionId: Int,
    val domain: String,
    val queryType: Int,
    val queryClass: Int,
    val ipHeaderLength: Int,
    val sourceIp: ByteArray,
    val destIp: ByteArray,
    val sourcePort: Int,
    val destPort: Int,
    val dnsPayloadOffset: Int,
    val dnsPayloadLength: Int,
    val questionEndOffset: Int,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedDnsPacket) return false
        return transactionId == other.transactionId &&
            domain == other.domain &&
            queryType == other.queryType &&
            queryClass == other.queryClass &&
            sourcePort == other.sourcePort &&
            destPort == other.destPort &&
            sourceIp.contentEquals(other.sourceIp) &&
            destIp.contentEquals(other.destIp)
    }

    override fun hashCode(): Int {
        var result = transactionId
        result = 31 * result + domain.hashCode()
        result = 31 * result + queryType
        result = 31 * result + sourcePort
        result = 31 * result + destPort
        return result
    }
}

/**
 * Parsed IPv4 + TCP segment header with bounded-buffer safety.
 */
data class ParsedTcpSegment(
    val sourceIp: ByteArray,
    val destIp: ByteArray,
    val sourcePort: Int,
    val destPort: Int,
    val seqNum: Long,
    val ackNum: Long,
    val flags: Int,
    val payloadLength: Int,
) {
    val isFin: Boolean get() = (flags and DnsPacketParser.TCP_FLAG_FIN) != 0
    val isSyn: Boolean get() = (flags and DnsPacketParser.TCP_FLAG_SYN) != 0
    val isRst: Boolean get() = (flags and DnsPacketParser.TCP_FLAG_RST) != 0
    val isAck: Boolean get() = (flags and DnsPacketParser.TCP_FLAG_ACK) != 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedTcpSegment) return false
        return sourcePort == other.sourcePort &&
            destPort == other.destPort &&
            seqNum == other.seqNum &&
            ackNum == other.ackNum &&
            flags == other.flags &&
            payloadLength == other.payloadLength &&
            sourceIp.contentEquals(other.sourceIp) &&
            destIp.contentEquals(other.destIp)
    }

    override fun hashCode(): Int {
        var result = sourcePort
        result = 31 * result + destPort
        result = 31 * result + seqNum.hashCode()
        result = 31 * result + ackNum.hashCode()
        result = 31 * result + flags
        return result
    }
}

/**
 * Parsed EDNS0 OPT record metadata from a DNS query.
 */
data class ParsedEdnsInfo(
    val hasEdns: Boolean = false,
    val clientUdpSize: Int = DnsPacketParser.DEFAULT_DNS_UDP_SIZE,
    val doBit: Boolean = false,
    val optUdpSizeOffsetInDns: Int = -1,
    val isCacheEligibleQuery: Boolean = true,
)

object DnsPacketParser {
    private const val MIN_IPV4_HEADER_LEN = 20
    private const val UDP_HEADER_LEN = 8
    private const val MIN_TCP_HEADER_LEN = 20
    private const val DNS_HEADER_LEN = 12
    const val PROTOCOL_TCP = 6
    const val PROTOCOL_UDP = 17
    const val DNS_PORT = 53
    const val DOT_PORT = 853
    const val TYPE_A = 1
    const val TYPE_AAAA = 28
    const val TYPE_OPT = 41
    const val TYPE_HTTPS = 65
    const val DEFAULT_DNS_UDP_SIZE = 512
    const val EDNS_CLAMP_UDP_SIZE = 1232
    const val MAX_TUN_MTU = 1500
    const val MAX_UDP_DELIVERY_PAYLOAD = MAX_TUN_MTU - MIN_IPV4_HEADER_LEN - UDP_HEADER_LEN // 1472
    const val MAX_DOMAIN_LENGTH = 253
    private const val MAX_LABEL_LENGTH = 63
    private const val MAX_POINTER_JUMPS = 16

    const val TCP_FLAG_FIN = 0x01
    const val TCP_FLAG_SYN = 0x02
    const val TCP_FLAG_RST = 0x04
    const val TCP_FLAG_ACK = 0x10

    const val RCODE_NOERROR = 0
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3

    /**
     * Extracts (protocol, destPort) for any IPv4 packet for privacy-safe diagnostic counting.
     */
    fun parseIpv4ProtoAndDestPort(packet: ByteArray, length: Int = packet.size): Pair<Int, Int>? {
        if (length < MIN_IPV4_HEADER_LEN || length > packet.size) return null
        val versionAndIhl = packet[0].toInt() and 0xFF
        if ((versionAndIhl ushr 4) != 4) return null
        val ipHeaderLen = (versionAndIhl and 0x0F) * 4
        if (ipHeaderLen < MIN_IPV4_HEADER_LEN || ipHeaderLen > length) return null
        val protocol = packet[9].toInt() and 0xFF
        val destPort = if ((protocol == PROTOCOL_TCP || protocol == PROTOCOL_UDP) &&
            ipHeaderLen + 4 <= length
        ) {
            readUInt16(packet, ipHeaderLen + 2)
        } else {
            0
        }
        return Pair(protocol, destPort)
    }

    /**
     * Parses an IPv4 + TCP segment with full IHL and TCP data-offset bounds checking.
     */
    fun parseIpv4Tcp(packet: ByteArray, length: Int = packet.size): ParsedTcpSegment? {
        if (length < MIN_IPV4_HEADER_LEN + MIN_TCP_HEADER_LEN || length > packet.size) {
            return null
        }

        val versionAndIhl = packet[0].toInt() and 0xFF
        if ((versionAndIhl ushr 4) != 4) return null

        val ipHeaderLen = (versionAndIhl and 0x0F) * 4
        if (ipHeaderLen < MIN_IPV4_HEADER_LEN) return null

        val ipTotalLen = readUInt16(packet, 2)
        if (ipTotalLen < ipHeaderLen + MIN_TCP_HEADER_LEN || ipTotalLen > length) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != PROTOCOL_TCP) return null

        val sourceIp = packet.copyOfRange(12, 16)
        val destIp = packet.copyOfRange(16, 20)

        val tcpOffset = ipHeaderLen
        val sourcePort = readUInt16(packet, tcpOffset)
        val destPort = readUInt16(packet, tcpOffset + 2)
        val seqNum = readUInt32(packet, tcpOffset + 4)
        val ackNum = readUInt32(packet, tcpOffset + 8)
        val tcpDataOffsetBytes = ((packet[tcpOffset + 12].toInt() and 0xFF) ushr 4) * 4
        if (tcpDataOffsetBytes < MIN_TCP_HEADER_LEN || tcpOffset + tcpDataOffsetBytes > ipTotalLen) {
            return null
        }
        val flags = packet[tcpOffset + 13].toInt() and 0xFF
        val payloadLength = (ipTotalLen - ipHeaderLen - tcpDataOffsetBytes).coerceAtLeast(0)

        return ParsedTcpSegment(
            sourceIp = sourceIp,
            destIp = destIp,
            sourcePort = sourcePort,
            destPort = destPort,
            seqNum = seqNum,
            ackNum = ackNum,
            flags = flags,
            payloadLength = payloadLength,
        )
    }

    /**
     * Builds a 40-byte IPv4 + TCP RST response per RFC 9293 §3.10.7.1:
     * - Incoming RST set -> returns null (never reply to RST).
     * - Incoming ACK set -> RST (no ACK), seq = incoming.ackNum, ack = 0.
     * - Otherwise -> RST|ACK, seq = 0, ack = incoming.seqNum + payloadLength + (SYN?1:0) + (FIN?1:0).
     */
    fun buildTcpRstResponse(segment: ParsedTcpSegment): ByteArray? {
        if (segment.isRst) return null

        val ipHeaderLen = MIN_IPV4_HEADER_LEN
        val tcpHeaderLen = MIN_TCP_HEADER_LEN
        val totalLen = ipHeaderLen + tcpHeaderLen
        val packet = ByteArray(totalLen)

        // IPv4 Header (20 bytes)
        packet[0] = 0x45.toByte()
        packet[1] = 0x00
        writeUInt16(packet, 2, totalLen)
        writeUInt16(packet, 4, (segment.sourcePort xor segment.destPort) and 0xFFFF)
        writeUInt16(packet, 6, 0x4000) // Don't Fragment
        packet[8] = 64.toByte()        // TTL 64
        packet[9] = PROTOCOL_TCP.toByte()
        System.arraycopy(segment.destIp, 0, packet, 12, 4)
        System.arraycopy(segment.sourceIp, 0, packet, 16, 4)
        writeUInt16(packet, 10, computeIpv4HeaderChecksum(packet, ipHeaderLen))

        // TCP Header (20 bytes)
        val tcpOffset = ipHeaderLen
        writeUInt16(packet, tcpOffset, segment.destPort)
        writeUInt16(packet, tcpOffset + 2, segment.sourcePort)

        val outSeq: Long
        val outAck: Long
        val outFlags: Int
        if (segment.isAck) {
            outSeq = segment.ackNum and 0xFFFFFFFFL
            outAck = 0L
            outFlags = TCP_FLAG_RST
        } else {
            val segLen = segment.payloadLength.toLong() +
                (if (segment.isSyn) 1L else 0L) +
                (if (segment.isFin) 1L else 0L)
            outSeq = 0L
            outAck = (segment.seqNum + segLen) and 0xFFFFFFFFL
            outFlags = TCP_FLAG_RST or TCP_FLAG_ACK
        }

        writeUInt32(packet, tcpOffset + 4, outSeq)
        writeUInt32(packet, tcpOffset + 8, outAck)
        packet[tcpOffset + 12] = 0x50.toByte() // Data offset = 5 (20 bytes)
        packet[tcpOffset + 13] = outFlags.toByte()
        writeUInt16(packet, tcpOffset + 14, 0) // Window = 0
        writeUInt16(packet, tcpOffset + 16, 0) // Checksum placeholder
        writeUInt16(packet, tcpOffset + 18, 0) // Urgent pointer = 0

        val tcpChecksum = computeTcpIpv4Checksum(packet, tcpOffset, tcpHeaderLen)
        writeUInt16(packet, tcpOffset + 16, tcpChecksum)
        return packet
    }

    /**
     * Parses an IPv4 UDP DNS query from [packet] within [length] bytes.
     * Returns null for non-IPv4, non-UDP, non-port-53, malformed, or truncated packets.
     */
    fun parseIpv4UdpDnsQuery(packet: ByteArray, length: Int = packet.size): ParsedDnsPacket? {
        if (length < MIN_IPV4_HEADER_LEN + UDP_HEADER_LEN + DNS_HEADER_LEN || length > packet.size) {
            return null
        }

        val versionAndIhl = packet[0].toInt() and 0xFF
        val version = versionAndIhl ushr 4
        if (version != 4) return null

        val ipHeaderLen = (versionAndIhl and 0x0F) * 4
        if (ipHeaderLen < MIN_IPV4_HEADER_LEN || length < ipHeaderLen + UDP_HEADER_LEN + DNS_HEADER_LEN) {
            return null
        }

        val ipTotalLen = readUInt16(packet, 2)
        if (ipTotalLen < ipHeaderLen + UDP_HEADER_LEN + DNS_HEADER_LEN || ipTotalLen > length) {
            return null
        }

        // Reject fragmented IPv4 packets (MF flag or non-zero fragment offset)
        val flagsAndFrag = readUInt16(packet, 6)
        if ((flagsAndFrag and 0x3FFF) != 0) return null

        val protocol = packet[9].toInt() and 0xFF
        if (protocol != PROTOCOL_UDP) return null

        val sourceIp = packet.copyOfRange(12, 16)
        val destIp = packet.copyOfRange(16, 20)

        val udpOffset = ipHeaderLen
        val sourcePort = readUInt16(packet, udpOffset)
        val destPort = readUInt16(packet, udpOffset + 2)
        if (destPort != DNS_PORT) return null

        val udpLength = readUInt16(packet, udpOffset + 4)
        if (udpLength < UDP_HEADER_LEN + DNS_HEADER_LEN || udpOffset + udpLength > ipTotalLen) {
            return null
        }

        val dnsOffset = udpOffset + UDP_HEADER_LEN
        val dnsLength = udpLength - UDP_HEADER_LEN

        val transactionId = readUInt16(packet, dnsOffset)
        val flags = readUInt16(packet, dnsOffset + 2)
        val isResponse = (flags and 0x8000) != 0
        if (isResponse) return null

        val questionCount = readUInt16(packet, dnsOffset + 4)
        if (questionCount < 1) return null

        val qnameStart = dnsOffset + DNS_HEADER_LEN
        val dnsEnd = dnsOffset + dnsLength
        val domainResult = parseQName(packet, qnameStart, dnsEnd) ?: return null
        val (domain, afterQname) = domainResult

        if (afterQname + 4 > dnsEnd) return null
        val queryType = readUInt16(packet, afterQname)
        val queryClass = readUInt16(packet, afterQname + 2)

        return ParsedDnsPacket(
            transactionId = transactionId,
            domain = domain,
            queryType = queryType,
            queryClass = queryClass,
            ipHeaderLength = ipHeaderLen,
            sourceIp = sourceIp,
            destIp = destIp,
            sourcePort = sourcePort,
            destPort = destPort,
            dnsPayloadOffset = dnsOffset,
            dnsPayloadLength = dnsLength,
            questionEndOffset = afterQname + 4,
        )
    }

    /**
     * Parses EDNS0 OPT record (root name 0x00, type 41) from a raw DNS query payload.
     * Malformed/unparseable additional sections safely fall back to clientUdpSize=512.
     */
    fun parseEdnsFromDnsQuery(dnsQuery: ByteArray, length: Int = dnsQuery.size): ParsedEdnsInfo {
        if (length < DNS_HEADER_LEN || length > dnsQuery.size) {
            return ParsedEdnsInfo(isCacheEligibleQuery = false)
        }
        val flags = readUInt16(dnsQuery, 2)
        val opcode = (flags ushr 11) and 0x0F
        val qdCount = readUInt16(dnsQuery, 4)
        val anCount = readUInt16(dnsQuery, 6)
        val nsCount = readUInt16(dnsQuery, 8)
        val arCount = readUInt16(dnsQuery, 10)

        val baseEligible = opcode == 0 && qdCount == 1 && anCount == 0 && nsCount == 0

        // Skip questions
        var offset = DNS_HEADER_LEN
        for (i in 0 until qdCount) {
            offset = skipDnsName(dnsQuery, offset, length) ?: return ParsedEdnsInfo(isCacheEligibleQuery = false)
            if (offset + 4 > length) return ParsedEdnsInfo(isCacheEligibleQuery = false)
            offset += 4
        }

        // Skip answer & authority records if present
        for (i in 0 until (anCount + nsCount)) {
            offset = skipDnsResourceRecord(dnsQuery, offset, length)
                ?: return ParsedEdnsInfo(isCacheEligibleQuery = false)
        }

        if (arCount == 0) {
            return ParsedEdnsInfo(
                hasEdns = false,
                clientUdpSize = DEFAULT_DNS_UDP_SIZE,
                doBit = false,
                optUdpSizeOffsetInDns = -1,
                isCacheEligibleQuery = baseEligible,
            )
        }

        var foundOpt = false
        var udpSize = DEFAULT_DNS_UDP_SIZE
        var doBit = false
        var udpSizeOffset = -1
        var singleOptionlessOpt = false

        for (i in 0 until arCount) {
            if (offset >= length) return ParsedEdnsInfo(isCacheEligibleQuery = false)
            val isRootName = (dnsQuery[offset].toInt() and 0xFF) == 0
            val nameEnd = skipDnsName(dnsQuery, offset, length)
                ?: return ParsedEdnsInfo(isCacheEligibleQuery = false)
            if (nameEnd + 10 > length) return ParsedEdnsInfo(isCacheEligibleQuery = false)
            val rrType = readUInt16(dnsQuery, nameEnd)
            val rrClass = readUInt16(dnsQuery, nameEnd + 2)
            val rrTtl = readUInt32(dnsQuery, nameEnd + 4)
            val rdLength = readUInt16(dnsQuery, nameEnd + 8)
            val rdStart = nameEnd + 10
            if (rdStart + rdLength > length) return ParsedEdnsInfo(isCacheEligibleQuery = false)

            if (isRootName && rrType == TYPE_OPT && !foundOpt) {
                foundOpt = true
                udpSize = rrClass.coerceAtLeast(DEFAULT_DNS_UDP_SIZE)
                doBit = (rrTtl and 0x8000L) != 0L
                udpSizeOffset = nameEnd + 2
                singleOptionlessOpt = (arCount == 1 && rdLength == 0 && !doBit)
            }
            offset = rdStart + rdLength
        }

        return ParsedEdnsInfo(
            hasEdns = foundOpt,
            clientUdpSize = udpSize,
            doBit = doBit,
            optUdpSizeOffsetInDns = udpSizeOffset,
            isCacheEligibleQuery = baseEligible && foundOpt && singleOptionlessOpt,
        )
    }

    /**
     * Returns a copy of [dnsQuery] with the EDNS0 OPT UDP payload size clamped to
     * `min(edns.clientUdpSize, maxUdpSize)` (default 1232). Original array is never mutated.
     */
    fun clampEdnsUdpSizeCopy(
        dnsQuery: ByteArray,
        edns: ParsedEdnsInfo,
        maxUdpSize: Int = EDNS_CLAMP_UDP_SIZE,
    ): ByteArray {
        val copy = dnsQuery.copyOf()
        if (edns.hasEdns && edns.optUdpSizeOffsetInDns in 0..(copy.size - 2)) {
            val clamped = minOf(edns.clientUdpSize, maxUdpSize).coerceAtLeast(DEFAULT_DNS_UDP_SIZE)
            if (clamped < edns.clientUdpSize) {
                writeUInt16(copy, edns.optUdpSizeOffsetInDns, clamped)
            }
        }
        return copy
    }

    /**
     * Extracts the minimum RR TTL (seconds) across Answer and Authority sections of a DNS response.
     * Handles name-compression pointers (0xC0xx), bounds-checks all offsets, and rejects pointer loops.
     * Returns null if the response is malformed or has no Answer/Authority RRs (excluding OPT).
     */
    fun extractMinTtlSeconds(dnsResponse: ByteArray, length: Int = dnsResponse.size): Int? {
        if (length < DNS_HEADER_LEN || length > dnsResponse.size) return null
        val qdCount = readUInt16(dnsResponse, 4)
        val anCount = readUInt16(dnsResponse, 6)
        val nsCount = readUInt16(dnsResponse, 8)
        val totalRr = anCount + nsCount
        if (totalRr <= 0) return null

        var offset = DNS_HEADER_LEN
        for (i in 0 until qdCount) {
            offset = skipDnsName(dnsResponse, offset, length) ?: return null
            if (offset + 4 > length) return null
            offset += 4
        }

        var minTtl: Long? = null
        for (i in 0 until totalRr) {
            offset = skipDnsName(dnsResponse, offset, length) ?: return null
            if (offset + 10 > length) return null
            val rrType = readUInt16(dnsResponse, offset)
            val ttl = readUInt32(dnsResponse, offset + 4)
            val rdLen = readUInt16(dnsResponse, offset + 8)
            offset += 10
            if (offset + rdLen > length) return null
            offset += rdLen

            if (rrType != TYPE_OPT) {
                minTtl = if (minTtl == null) ttl else minOf(minTtl, ttl)
            }
        }
        return minTtl?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()
    }

    /**
     * Validates that an upstream DNS response matches the original query's transaction ID,
     * has QR=1, and echoes the same question (QNAME, QTYPE, QCLASS).
     */
    fun validateUpstreamDnsResponse(
        query: ParsedDnsPacket,
        response: ByteArray,
        length: Int = response.size,
    ): Boolean {
        if (length < DNS_HEADER_LEN || length > response.size) return false
        val respId = readUInt16(response, 0)
        if (respId != query.transactionId) return false
        val flags = readUInt16(response, 2)
        if ((flags and 0x8000) == 0) return false // Must be a response (QR=1)
        val qdCount = readUInt16(response, 4)
        if (qdCount < 1) return false

        val parsedQName = parseCompressedName(response, DNS_HEADER_LEN, length) ?: return false
        val (respDomain, afterName) = parsedQName
        if (afterName + 4 > length) return false
        val respType = readUInt16(response, afterName)
        val respClass = readUInt16(response, afterName + 2)
        return respDomain.equals(query.domain, ignoreCase = true) &&
            respType == query.queryType &&
            respClass == query.queryClass
    }

    fun isTruncatedResponse(dnsResponse: ByteArray, length: Int = dnsResponse.size): Boolean {
        if (length < DNS_HEADER_LEN || length > dnsResponse.size) return false
        val flags = readUInt16(dnsResponse, 2)
        return (flags and 0x0200) != 0
    }

    fun getResponseRcode(dnsResponse: ByteArray, length: Int = dnsResponse.size): Int {
        if (length < DNS_HEADER_LEN || length > dnsResponse.size) return -1
        return readUInt16(dnsResponse, 2) and 0x0F
    }

    /**
     * Builds a sinkhole IPv4+UDP+DNS response packet:
     * - For IPv4 `A` queries: returns `0.0.0.0` (NOERROR)
     * - For `AAAA` or other types: returns `NXDOMAIN` (RCODE 3) so clients fail fast.
     */
    fun buildSinkholeResponse(originalPacket: ByteArray, query: ParsedDnsPacket): ByteArray {
        val questionBytesLen = query.questionEndOffset - (query.dnsPayloadOffset + DNS_HEADER_LEN)
        val isARecord = query.queryType == TYPE_A
        val answerLen = if (isARecord) 16 else 0
        val dnsResponseLen = DNS_HEADER_LEN + questionBytesLen + answerLen

        val dnsPayload = ByteArray(dnsResponseLen)
        val buf = ByteBuffer.wrap(dnsPayload)

        buf.putShort(query.transactionId.toShort())
        val flags = if (isARecord) 0x8180 else 0x8183
        buf.putShort(flags.toShort())
        buf.putShort(1) // QDCOUNT = 1
        buf.putShort(if (isARecord) 1 else 0) // ANCOUNT
        buf.putShort(0) // NSCOUNT
        buf.putShort(0) // ARCOUNT

        System.arraycopy(
            originalPacket,
            query.dnsPayloadOffset + DNS_HEADER_LEN,
            dnsPayload,
            DNS_HEADER_LEN,
            questionBytesLen,
        )

        if (isARecord) {
            val answerOffset = DNS_HEADER_LEN + questionBytesLen
            val ansBuf = ByteBuffer.wrap(dnsPayload, answerOffset, answerLen)
            ansBuf.putShort(0xC00C.toShort())
            ansBuf.putShort(TYPE_A.toShort())
            ansBuf.putShort(1)
            ansBuf.putInt(60)
            ansBuf.putShort(4)
            ansBuf.put(byteArrayOf(0, 0, 0, 0))
        }

        return wrapDnsResponseInIpv4Udp(query, dnsPayload, dnsPayload.size)
    }

    /**
     * Builds a well-formed DNS SERVFAIL (RCODE 2) IPv4+UDP response preserving ID, RD, and Question.
     */
    fun buildServFailResponse(originalPacket: ByteArray, query: ParsedDnsPacket): ByteArray {
        return buildHeaderOnlyDnsResponse(
            originalPacket = originalPacket,
            query = query,
            setTcBit = false,
            rcode = RCODE_SERVFAIL,
        )
    }

    /**
     * Builds a well-formed DNS truncated (TC=1, RCODE=0) IPv4+UDP response preserving ID, RD, and Question.
     */
    fun buildTruncatedResponse(originalPacket: ByteArray, query: ParsedDnsPacket): ByteArray {
        return buildHeaderOnlyDnsResponse(
            originalPacket = originalPacket,
            query = query,
            setTcBit = true,
            rcode = RCODE_NOERROR,
        )
    }

    private fun buildHeaderOnlyDnsResponse(
        originalPacket: ByteArray,
        query: ParsedDnsPacket,
        setTcBit: Boolean,
        rcode: Int,
    ): ByteArray {
        val questionBytesLen = query.questionEndOffset - (query.dnsPayloadOffset + DNS_HEADER_LEN)
        val dnsPayload = ByteArray(DNS_HEADER_LEN + questionBytesLen)
        val buf = ByteBuffer.wrap(dnsPayload)

        val origFlags = readUInt16(originalPacket, query.dnsPayloadOffset + 2)
        val rdBit = origFlags and 0x0100
        val tcBit = if (setTcBit) 0x0200 else 0
        val outFlags = 0x8000 or rdBit or tcBit or 0x0080 or (rcode and 0x0F)

        buf.putShort(query.transactionId.toShort())
        buf.putShort(outFlags.toShort())
        buf.putShort(1) // QDCOUNT = 1
        buf.putShort(0) // ANCOUNT = 0
        buf.putShort(0) // NSCOUNT = 0
        buf.putShort(0) // ARCOUNT = 0

        System.arraycopy(
            originalPacket,
            query.dnsPayloadOffset + DNS_HEADER_LEN,
            dnsPayload,
            DNS_HEADER_LEN,
            questionBytesLen,
        )

        return wrapDnsResponseInIpv4Udp(query, dnsPayload, dnsPayload.size)
    }

    /**
     * Wraps an upstream DNS response payload into a valid IPv4 + UDP packet addressed back
     * to the original requester.
     */
    fun wrapDnsResponseInIpv4Udp(
        query: ParsedDnsPacket,
        dnsResponsePayload: ByteArray,
        dnsResponseLength: Int = dnsResponsePayload.size,
    ): ByteArray {
        val ipHeaderLen = MIN_IPV4_HEADER_LEN
        val udpLen = UDP_HEADER_LEN + dnsResponseLength
        val totalLen = ipHeaderLen + udpLen
        val packet = ByteArray(totalLen)

        packet[0] = 0x45.toByte()
        packet[1] = 0x00
        writeUInt16(packet, 2, totalLen)
        writeUInt16(packet, 4, query.transactionId and 0xFFFF)
        writeUInt16(packet, 6, 0x4000)
        packet[8] = 64.toByte()
        packet[9] = PROTOCOL_UDP.toByte()
        System.arraycopy(query.destIp, 0, packet, 12, 4)
        System.arraycopy(query.sourceIp, 0, packet, 16, 4)

        val ipChecksum = computeIpv4HeaderChecksum(packet, ipHeaderLen)
        writeUInt16(packet, 10, ipChecksum)

        val udpOffset = ipHeaderLen
        writeUInt16(packet, udpOffset, query.destPort)
        writeUInt16(packet, udpOffset + 2, query.sourcePort)
        writeUInt16(packet, udpOffset + 4, udpLen)
        writeUInt16(packet, udpOffset + 6, 0)

        System.arraycopy(dnsResponsePayload, 0, packet, udpOffset + UDP_HEADER_LEN, dnsResponseLength)

        val udpChecksum = computeUdpIpv4Checksum(packet, ipHeaderLen, udpLen)
        writeUInt16(packet, udpOffset + 6, udpChecksum)
        return packet
    }

    private fun parseQName(packet: ByteArray, start: Int, end: Int): Pair<String, Int>? {
        val labels = ArrayList<String>(4)
        var offset = start
        var totalChars = 0

        while (offset < end) {
            val labelLen = packet[offset].toInt() and 0xFF
            if (labelLen == 0) {
                if (labels.isEmpty()) return null
                return Pair(labels.joinToString(".").lowercase(Locale.ROOT), offset + 1)
            }
            if ((labelLen and 0xC0) != 0) return null
            if (labelLen > MAX_LABEL_LENGTH) return null
            offset += 1
            if (offset + labelLen > end) return null

            totalChars += labelLen + if (labels.isNotEmpty()) 1 else 0
            if (totalChars > MAX_DOMAIN_LENGTH) return null

            val label = String(packet, offset, labelLen, Charsets.US_ASCII)
            labels.add(label)
            offset += labelLen
        }
        return null
    }

    /**
     * Parses a DNS name supporting RFC 1035 compression pointers (0xC0xx) with loop protection.
     * Returns (lowercase domain, offset immediately following the name in the original stream).
     */
    private fun parseCompressedName(dns: ByteArray, start: Int, end: Int): Pair<String, Int>? {
        val labels = ArrayList<String>(4)
        var offset = start
        var streamEndOffset = -1
        var jumps = 0
        var totalChars = 0
        val visited = HashSet<Int>()

        while (offset < end) {
            val b = dns[offset].toInt() and 0xFF
            if (b == 0) {
                val nextStream = if (streamEndOffset == -1) offset + 1 else streamEndOffset
                return Pair(labels.joinToString(".").lowercase(Locale.ROOT), nextStream)
            }
            if ((b and 0xC0) == 0xC0) {
                if (offset + 1 >= end) return null
                val ptr = ((b and 0x3F) shl 8) or (dns[offset + 1].toInt() and 0xFF)
                if (ptr < DNS_HEADER_LEN || ptr >= end || !visited.add(ptr) || ++jumps > MAX_POINTER_JUMPS) return null
                if (streamEndOffset == -1) streamEndOffset = offset + 2
                offset = ptr
            } else if ((b and 0xC0) != 0) {
                return null // Invalid label bits 01 / 10
            } else {
                if (b > MAX_LABEL_LENGTH || offset + 1 + b > end) return null
                totalChars += b + if (labels.isNotEmpty()) 1 else 0
                if (totalChars > MAX_DOMAIN_LENGTH) return null
                labels.add(String(dns, offset + 1, b, Charsets.US_ASCII))
                offset += 1 + b
            }
        }
        return null
    }

    private fun skipDnsName(dns: ByteArray, start: Int, end: Int): Int? {
        var offset = start
        var streamEnd = -1
        var jumps = 0
        val visited = HashSet<Int>()

        while (offset < end) {
            val b = dns[offset].toInt() and 0xFF
            if (b == 0) return if (streamEnd == -1) offset + 1 else streamEnd
            if ((b and 0xC0) == 0xC0) {
                if (offset + 1 >= end) return null
                val ptr = ((b and 0x3F) shl 8) or (dns[offset + 1].toInt() and 0xFF)
                if (ptr < DNS_HEADER_LEN || ptr >= end || !visited.add(ptr) || ++jumps > MAX_POINTER_JUMPS) return null
                if (streamEnd == -1) streamEnd = offset + 2
                offset = ptr
            } else if ((b and 0xC0) != 0) {
                return null
            } else {
                if (b > MAX_LABEL_LENGTH || offset + 1 + b > end) return null
                offset += 1 + b
            }
        }
        return null
    }

    private fun skipDnsResourceRecord(dns: ByteArray, start: Int, end: Int): Int? {
        val afterName = skipDnsName(dns, start, end) ?: return null
        if (afterName + 10 > end) return null
        val rdLen = readUInt16(dns, afterName + 8)
        val next = afterName + 10 + rdLen
        return if (next <= end) next else null
    }

    internal fun computeIpv4HeaderChecksum(packet: ByteArray, headerLen: Int): Int {
        var sum = 0
        var i = 0
        while (i < headerLen) {
            if (i != 10) {
                sum += readUInt16(packet, i)
            }
            i += 2
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    internal fun computeUdpIpv4Checksum(packet: ByteArray, udpOffset: Int, udpLen: Int): Int {
        val raw = computeTransportIpv4Checksum(packet, PROTOCOL_UDP, udpOffset, udpLen, checksumFieldOffset = 6)
        return if (raw == 0) 0xFFFF else raw
    }

    internal fun computeTcpIpv4Checksum(packet: ByteArray, tcpOffset: Int, tcpLen: Int): Int {
        return computeTransportIpv4Checksum(packet, PROTOCOL_TCP, tcpOffset, tcpLen, checksumFieldOffset = 16)
    }

    private fun computeTransportIpv4Checksum(
        packet: ByteArray,
        protocol: Int,
        transportOffset: Int,
        transportLen: Int,
        checksumFieldOffset: Int,
    ): Int {
        var sum = 0
        sum += readUInt16(packet, 12)
        sum += readUInt16(packet, 14)
        sum += readUInt16(packet, 16)
        sum += readUInt16(packet, 18)
        sum += protocol
        sum += transportLen

        var i = transportOffset
        val end = transportOffset + transportLen
        val skipAt = transportOffset + checksumFieldOffset
        while (i + 1 < end) {
            if (i != skipAt) {
                sum += readUInt16(packet, i)
            }
            i += 2
        }
        if (i < end) {
            sum += (packet[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun readUInt16(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
    }

    private fun readUInt32(bytes: ByteArray, offset: Int): Long {
        return ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
    }

    private fun writeUInt16(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 1] = (value and 0xFF).toByte()
    }

    private fun writeUInt32(bytes: ByteArray, offset: Int, value: Long) {
        bytes[offset] = ((value ushr 24) and 0xFF).toByte()
        bytes[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        bytes[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        bytes[offset + 3] = (value and 0xFF).toByte()
    }
}
