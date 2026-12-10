package app.murmur.core.net

/** Hostname and application-protocol hints from the first outbound bytes of a flow. Read-only, no decryption. */
object Sniff {

    /** Result of looking at a flow's opening bytes. */
    sealed interface Hint {
        /** Not enough bytes yet to decide. */
        data object NeedMore : Hint
        /** Decided: [host] may be null when the protocol carries none. */
        data class Found(val l7: String?, val host: String?) : Hint
    }

    private val HTTP_METHODS = listOf("GET ", "POST ", "HEAD ", "PUT ", "DELETE ", "OPTIONS ", "PATCH ", "CONNECT ", "TRACE ")

    /** Inspects the start of a TCP client stream (b[0, len)). */
    fun tcpClientHello(b: ByteArray, len: Int, dstPort: Int): Hint {
        if (len <= 0) return Hint.NeedMore
        if (u8(b, 0) == 0x16) {
            if (len < 5) return Hint.NeedMore
            val recLen = u16(b, 3)
            val l7 = if (dstPort == 853) "DoT" else if (dstPort == 443 || dstPort == 8443) "HTTPS" else "TLS"
            return when (val sni = tlsSni(b, 5, minOf(len - 5, recLen))) {
                null -> if (len - 5 < recLen) Hint.NeedMore else Hint.Found(l7, null)
                "" -> Hint.Found(l7, null)
                else -> Hint.Found(l7, sni)
            }
        }
        val headLen = minOf(len, 8)
        val head = String(CharArray(headLen) { (b[it].toInt() and 0xFF).toChar() })
        if (HTTP_METHODS.any { it.startsWith(head) && head.length < it.length }) return Hint.NeedMore
        if (HTTP_METHODS.any { head.startsWith(it) }) {
            val host = httpHost(b, len)
            if (host == null && len < 4096 && !containsHeaderEnd(b, len)) return Hint.NeedMore
            return Hint.Found("HTTP", host)
        }
        if (len >= 4 && head.startsWith("SSH-")) return Hint.Found("SSH", null)
        return Hint.Found(null, null)
    }

    private fun containsHeaderEnd(b: ByteArray, len: Int): Boolean {
        for (i in 0..len - 4) if (b[i] == '\r'.code.toByte() && b[i + 1] == '\n'.code.toByte() && b[i + 2] == '\r'.code.toByte() && b[i + 3] == '\n'.code.toByte()) return true
        return false
    }

    /**
     * Parses a TLS handshake ClientHello starting at [off] (after the 5-byte record header) with
     * [avail] bytes available. Returns the SNI, "" when the hello is complete but has no SNI, or
     * null when more bytes are needed (or the data is not a ClientHello).
     */
    fun tlsSni(b: ByteArray, off: Int, avail: Int): String? {
        val end = off + avail
        if (avail < 4 || u8(b, off) != 0x01) return if (avail < 4) null else ""
        var p = off + 4 + 2 + 32 // handshake hdr, version, random
        if (p + 1 > end) return null
        p += 1 + u8(b, p) // session id
        if (p + 2 > end) return null
        p += 2 + u16(b, p) // cipher suites
        if (p + 1 > end) return null
        p += 1 + u8(b, p) // compression
        if (p + 2 > end) return null
        val extEnd = p + 2 + u16(b, p)
        p += 2
        while (p + 4 <= end && p + 4 <= extEnd) {
            val type = u16(b, p)
            val l = u16(b, p + 2)
            p += 4
            if (type == 0) {
                if (p + l > end) return null
                // server_name_list: len(2) then entries type(1) len(2) name
                var q = p + 2
                while (q + 3 <= p + l) {
                    val nt = u8(b, q)
                    val nl = u16(b, q + 1)
                    q += 3
                    if (q + nl > p + l) break
                    if (nt == 0) {
                        val s = String(CharArray(nl) { (b[q + it].toInt() and 0xFF).toChar() }).lowercase()
                        return if (isHostname(s)) s else ""
                    }
                    q += nl
                }
                return ""
            }
            p += l
        }
        return if (extEnd <= end) "" else null
    }

    /** Host header value (without port) from an HTTP/1.x request head. */
    fun httpHost(b: ByteArray, len: Int): String? {
        val text = String(CharArray(minOf(len, 4096)) { (b[it].toInt() and 0xFF).toChar() })
        val idx = text.indexOf("\r\nhost:", ignoreCase = true)
        if (idx < 0) return null
        val start = idx + 7
        val eol = text.indexOf("\r\n", start)
        if (eol < 0) return null
        var v = text.substring(start, eol).trim().lowercase()
        v = if (v.startsWith("[")) v.substringAfter('[').substringBefore(']') else v.substringBefore(':')
        return v.takeIf { it.isNotEmpty() && it.length <= 253 }
    }

    fun isHostname(s: String): Boolean =
        s.isNotEmpty() && s.length <= 253 && s.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }

    /** Protocol guess from ports alone. Payload-based guesses override this. */
    fun l7ForPorts(proto: Int, dstPort: Int, srcPort: Int): String? {
        if (proto == PROTO_ICMP || proto == PROTO_ICMPV6) return "ICMP"
        if (proto == PROTO_UDP) return when (dstPort) {
            53 -> "DNS"
            443 -> "QUIC"
            123 -> "NTP"
            5353 -> "mDNS"
            67, 68 -> "DHCP"
            1900 -> "SSDP"
            3478, 3479, 5349, 19302, 19305 -> "STUN"
            500, 4500 -> "IPsec"
            1194 -> "OpenVPN"
            51820 -> "WireGuard"
            137, 138 -> "NetBIOS"
            5060 -> "SIP"
            else -> if (srcPort == 53) "DNS" else null
        }
        if (proto == PROTO_TCP) return when (dstPort) {
            443, 8443 -> "HTTPS"
            80, 8080 -> "HTTP"
            853 -> "DoT"
            53 -> "DNS"
            22 -> "SSH"
            21 -> "FTP"
            25, 465, 587 -> "SMTP"
            110, 995 -> "POP3"
            143, 993 -> "IMAP"
            5228, 5229, 5230 -> "Push"
            5222, 5223 -> "XMPP"
            1883, 8883 -> "MQTT"
            3389 -> "RDP"
            else -> null
        }
        return null
    }

    /** Payload-based UDP refinement (QUIC long header, NTP, DNS). */
    fun udpL7(b: ByteArray, off: Int, len: Int, dstPort: Int): String? {
        if (len >= 6 && (u8(b, off) and 0xC0) == 0xC0) {
            val version = s32(b, off + 1)
            if (version == 1 || version == 0x6b3343cf || (version ushr 8) == 0xff0000 || version == 0) return "QUIC"
        }
        if (dstPort == 123 && len >= 48) return "NTP"
        return null
    }
}
