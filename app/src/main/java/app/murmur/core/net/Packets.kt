package app.murmur.core.net

/*
 * Pure-Kotlin IPv4/IPv6 + TCP/UDP/ICMP parsing and packet building for the user-space
 * forwarding stack. No Android dependencies, so everything here is checkable on any JVM.
 */

const val PROTO_ICMP = 1
const val PROTO_TCP = 6
const val PROTO_UDP = 17
const val PROTO_ICMPV6 = 58

const val TCP_FIN = 0x01
const val TCP_SYN = 0x02
const val TCP_RST = 0x04
const val TCP_PSH = 0x08
const val TCP_ACK = 0x10

internal fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
internal fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
internal fun s32(b: ByteArray, i: Int) =
    ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or
        ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)

internal fun put16(b: ByteArray, i: Int, v: Int) { b[i] = (v ushr 8).toByte(); b[i + 1] = v.toByte() }
internal fun put32(b: ByteArray, i: Int, v: Int) {
    b[i] = (v ushr 24).toByte(); b[i + 1] = (v ushr 16).toByte(); b[i + 2] = (v ushr 8).toByte(); b[i + 3] = v.toByte()
}

/**
 * A parsed IP packet. [buf] is owned by the packet (the engine copies each TUN read).
 * Offsets are absolute in [buf]. Only the fields relevant to [protocol] are meaningful.
 */
class IpPacket(
    val buf: ByteArray,
    val length: Int,
    val ipVersion: Int,
    val src: ByteArray,
    val dst: ByteArray,
    val protocol: Int,
    /** Offset of the transport header. */
    val l4Offset: Int,
    /** Offset of the transport payload. */
    val payloadOffset: Int,
    val payloadLength: Int,
    val srcPort: Int = 0,
    val dstPort: Int = 0,
    val tcpSeq: Int = 0,
    val tcpAck: Int = 0,
    val tcpFlags: Int = 0,
    val tcpWindow: Int = 0,
    /** MSS option from a SYN, or 0 when absent. */
    val tcpMss: Int = 0,
    val icmpType: Int = 0,
) {
    fun has(flag: Int) = (tcpFlags and flag) != 0
}

object Packets {

    /** Returns null for anything we cannot or will not handle (fragments, truncated, unknown). */
    fun parse(buf: ByteArray, length: Int): IpPacket? {
        if (length < 20) return null
        return when (u8(buf, 0) ushr 4) {
            4 -> parseV4(buf, length)
            6 -> parseV6(buf, length)
            else -> null
        }
    }

    private fun parseV4(b: ByteArray, len: Int): IpPacket? {
        val ihl = (u8(b, 0) and 0x0F) * 4
        if (ihl < 20 || ihl > len) return null
        val total = u16(b, 2)
        if (total < ihl || total > len) return null
        val frag = u16(b, 6)
        if ((frag and 0x2000) != 0 || (frag and 0x1FFF) != 0) return null // MF set or non-zero offset
        val proto = u8(b, 9)
        val src = b.copyOfRange(12, 16)
        val dst = b.copyOfRange(16, 20)
        return parseL4(b, total, 4, src, dst, proto, ihl)
    }

    private fun parseV6(b: ByteArray, len: Int): IpPacket? {
        if (len < 40) return null
        val total = 40 + u16(b, 4)
        if (total > len) return null
        var next = u8(b, 6)
        var off = 40
        // Skip extension headers we understand; drop fragments and anything exotic.
        var guard = 0
        while (guard++ < 8) {
            when (next) {
                0, 43, 60 -> { // hop-by-hop, routing, destination options
                    if (off + 8 > total) return null
                    val n = u8(b, off)
                    off += (u8(b, off + 1) + 1) * 8
                    next = n
                }
                51 -> { // AH
                    if (off + 8 > total) return null
                    val n = u8(b, off)
                    off += (u8(b, off + 1) + 2) * 4
                    next = n
                }
                44 -> return null // fragment
                else -> break
            }
        }
        if (off > total) return null
        val src = b.copyOfRange(8, 24)
        val dst = b.copyOfRange(24, 40)
        return parseL4(b, total, 6, src, dst, next, off)
    }

    private fun parseL4(b: ByteArray, total: Int, ver: Int, src: ByteArray, dst: ByteArray, proto: Int, off: Int): IpPacket? {
        when (proto) {
            PROTO_TCP -> {
                if (off + 20 > total) return null
                val dataOff = (u8(b, off + 12) ushr 4) * 4
                if (dataOff < 20 || off + dataOff > total) return null
                var mss = 0
                val flags = u8(b, off + 13)
                if ((flags and TCP_SYN) != 0) {
                    var o = off + 20
                    val end = off + dataOff
                    while (o < end) {
                        val kind = u8(b, o)
                        if (kind == 0) break
                        if (kind == 1) { o++; continue }
                        if (o + 1 >= end) break
                        val l = u8(b, o + 1)
                        if (l < 2 || o + l > end) break
                        if (kind == 2 && l == 4) mss = u16(b, o + 2)
                        o += l
                    }
                }
                return IpPacket(
                    b, total, ver, src, dst, proto, off, off + dataOff, total - off - dataOff,
                    srcPort = u16(b, off), dstPort = u16(b, off + 2),
                    tcpSeq = s32(b, off + 4), tcpAck = s32(b, off + 8), tcpFlags = flags,
                    tcpWindow = u16(b, off + 14), tcpMss = mss,
                )
            }
            PROTO_UDP -> {
                if (off + 8 > total) return null
                val ulen = u16(b, off + 4)
                val plen = if (ulen in 8..(total - off)) ulen - 8 else total - off - 8
                return IpPacket(b, total, ver, src, dst, proto, off, off + 8, plen, srcPort = u16(b, off), dstPort = u16(b, off + 2))
            }
            PROTO_ICMP, PROTO_ICMPV6 -> {
                if (off + 4 > total) return null
                return IpPacket(b, total, ver, src, dst, proto, off, off + 4, total - off - 4, icmpType = u8(b, off))
            }
            else -> return IpPacket(b, total, ver, src, dst, proto, off, off, total - off)
        }
    }

    // ---- checksums ------------------------------------------------------------------------

    /** Adds 16-bit big-endian words of b[off, off+len) to [sum] (one's complement accumulation, unfolded). */
    fun sumWords(b: ByteArray, off: Int, len: Int, sum: Long = 0): Long {
        var s = sum
        var i = off
        val end = off + len
        while (i + 1 < end) { s += u16(b, i); i += 2 }
        if (i < end) s += (u8(b, i) shl 8)
        return s
    }

    fun fold(sum: Long): Int {
        var s = sum
        while (s ushr 16 != 0L) s = (s and 0xFFFF) + (s ushr 16)
        return (s.toInt().inv()) and 0xFFFF
    }

    fun ipv4HeaderChecksum(b: ByteArray, off: Int, ihl: Int): Int = fold(sumWords(b, off, ihl))

    /** Transport checksum including the pseudo-header for the packet already laid out in [b]. */
    fun transportChecksum(b: ByteArray, ver: Int, src: ByteArray, dst: ByteArray, proto: Int, l4Off: Int, l4Len: Int): Int {
        var s = sumWords(src, 0, src.size)
        s = sumWords(dst, 0, dst.size, s)
        if (ver == 4) {
            s += proto
            s += l4Len
        } else {
            s += (l4Len ushr 16) and 0xFFFF
            s += l4Len and 0xFFFF
            s += proto
        }
        s = sumWords(b, l4Off, l4Len, s)
        return fold(s)
    }

    /** True if the IPv4 header and TCP/UDP checksum verify (used by self-checks). */
    fun verify(p: IpPacket): Boolean {
        if (p.ipVersion == 4) {
            val ihl = (u8(p.buf, 0) and 0x0F) * 4
            if (fold(sumWords(p.buf, 0, ihl)) != 0) return false
        }
        if (p.protocol != PROTO_TCP && p.protocol != PROTO_UDP) return true
        return transportChecksum(p.buf, p.ipVersion, p.src, p.dst, p.protocol, p.l4Offset, p.length - p.l4Offset) == 0
    }

    // ---- building --------------------------------------------------------------------------

    private var ipId = 0

    private fun ipHeaderLen(ver: Int) = if (ver == 4) 20 else 40

    private fun writeIpHeader(b: ByteArray, ver: Int, src: ByteArray, dst: ByteArray, proto: Int, l4Len: Int) {
        if (ver == 4) {
            b[0] = 0x45; b[1] = 0
            put16(b, 2, 20 + l4Len)
            put16(b, 4, (ipId++) and 0xFFFF)
            put16(b, 6, 0x4000) // DF
            b[8] = 64; b[9] = proto.toByte()
            put16(b, 10, 0)
            System.arraycopy(src, 0, b, 12, 4)
            System.arraycopy(dst, 0, b, 16, 4)
            put16(b, 10, ipv4HeaderChecksum(b, 0, 20))
        } else {
            put32(b, 0, 0x60000000)
            put16(b, 4, l4Len)
            b[6] = proto.toByte(); b[7] = 64
            System.arraycopy(src, 0, b, 8, 16)
            System.arraycopy(dst, 0, b, 24, 16)
        }
    }

    /**
     * Builds a complete TCP segment. [mss] > 0 adds an MSS option (SYN-ACK only).
     */
    fun buildTcp(
        ver: Int, src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int,
        seq: Int, ack: Int, flags: Int, window: Int,
        data: ByteArray? = null, dataOff: Int = 0, dataLen: Int = 0, mss: Int = 0,
    ): ByteArray {
        val ipLen = ipHeaderLen(ver)
        val optLen = if (mss > 0) 4 else 0
        val tcpLen = 20 + optLen + dataLen
        val b = ByteArray(ipLen + tcpLen)
        writeIpHeader(b, ver, src, dst, PROTO_TCP, tcpLen)
        val o = ipLen
        put16(b, o, srcPort); put16(b, o + 2, dstPort)
        put32(b, o + 4, seq); put32(b, o + 8, ack)
        b[o + 12] = (((20 + optLen) / 4) shl 4).toByte()
        b[o + 13] = flags.toByte()
        put16(b, o + 14, window.coerceIn(0, 0xFFFF))
        if (mss > 0) { b[o + 20] = 2; b[o + 21] = 4; put16(b, o + 22, mss) }
        if (dataLen > 0 && data != null) System.arraycopy(data, dataOff, b, o + 20 + optLen, dataLen)
        put16(b, o + 16, transportChecksum(b, ver, src, dst, PROTO_TCP, o, tcpLen))
        return b
    }

    fun buildUdp(
        ver: Int, src: ByteArray, dst: ByteArray, srcPort: Int, dstPort: Int,
        data: ByteArray, dataOff: Int, dataLen: Int,
    ): ByteArray {
        val ipLen = ipHeaderLen(ver)
        val udpLen = 8 + dataLen
        val b = ByteArray(ipLen + udpLen)
        writeIpHeader(b, ver, src, dst, PROTO_UDP, udpLen)
        val o = ipLen
        put16(b, o, srcPort); put16(b, o + 2, dstPort)
        put16(b, o + 4, udpLen)
        System.arraycopy(data, dataOff, b, o + 8, dataLen)
        var c = transportChecksum(b, ver, src, dst, PROTO_UDP, o, udpLen)
        if (c == 0) c = 0xFFFF
        put16(b, o + 6, c)
        return b
    }

    /** RST answering an unexpected/refused segment [p] (RFC 793 reset generation). */
    fun buildRstFor(p: IpPacket): ByteArray {
        return if (p.has(TCP_ACK)) {
            buildTcp(p.ipVersion, p.dst, p.src, p.dstPort, p.srcPort, p.tcpAck, 0, TCP_RST, 0)
        } else {
            var segLen = p.payloadLength
            if (p.has(TCP_SYN)) segLen++
            if (p.has(TCP_FIN)) segLen++
            buildTcp(p.ipVersion, p.dst, p.src, p.dstPort, p.srcPort, 0, p.tcpSeq + segLen, TCP_RST or TCP_ACK, 0)
        }
    }

    // ---- addresses -------------------------------------------------------------------------

    fun ipToString(a: ByteArray): String {
        if (a.size == 4) return "${a[0].toInt() and 0xFF}.${a[1].toInt() and 0xFF}.${a[2].toInt() and 0xFF}.${a[3].toInt() and 0xFF}"
        // RFC 5952 compressed form.
        val w = IntArray(8) { u16(a, it * 2) }
        var bestStart = -1; var bestLen = 0
        var i = 0
        while (i < 8) {
            if (w[i] == 0) {
                var j = i
                while (j < 8 && w[j] == 0) j++
                if (j - i > bestLen && j - i >= 2) { bestStart = i; bestLen = j - i }
                i = j
            } else i++
        }
        val sb = StringBuilder()
        i = 0
        while (i < 8) {
            if (i == bestStart) {
                sb.append("::"); i += bestLen; continue
            }
            if (sb.isNotEmpty() && !sb.endsWith(":")) sb.append(':')
            sb.append(Integer.toHexString(w[i]))
            i++
        }
        return sb.toString()
    }

    /** Parses a numeric IPv4/IPv6 literal without any name resolution. Null if not a literal. */
    fun parseIp(s: String): ByteArray? {
        val t = s.trim().removePrefix("[").removeSuffix("]")
        if (t.isEmpty()) return null
        if (':' !in t) {
            val parts = t.split('.')
            if (parts.size != 4) return null
            val out = ByteArray(4)
            for (k in 0..3) {
                val v = parts[k].toIntOrNull() ?: return null
                if (v !in 0..255 || parts[k].isEmpty() || parts[k].length > 3) return null
                out[k] = v.toByte()
            }
            return out
        }
        // IPv6, optionally with an embedded IPv4 tail.
        var body = t.substringBefore('%')
        var tail: ByteArray? = null
        val lastColon = body.lastIndexOf(':')
        if ('.' in body.substring(lastColon + 1)) {
            tail = parseIp(body.substring(lastColon + 1)) ?: return null
            body = body.substring(0, lastColon + 1) + "0:0"
        }
        val dbl = body.indexOf("::")
        if (dbl >= 0 && body.indexOf("::", dbl + 1) >= 0) return null
        fun groups(x: String): List<Int>? =
            if (x.isEmpty()) emptyList() else x.split(':').map { g -> if (g.length in 1..4) g.toIntOrNull(16) ?: return null else return null }
        val words: List<Int> = if (dbl >= 0) {
            val head = groups(body.substring(0, dbl)) ?: return null
            val rest = groups(body.substring(dbl + 2)) ?: return null
            if (head.size + rest.size > 7) return null
            head + List(8 - head.size - rest.size) { 0 } + rest
        } else groups(body)?.takeIf { it.size == 8 } ?: return null
        val out = ByteArray(16)
        for (k in 0 until 8) put16(out, k * 2, words[k])
        if (tail != null) System.arraycopy(tail, 0, out, 12, 4)
        return out
    }
}
