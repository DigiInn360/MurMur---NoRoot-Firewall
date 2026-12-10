package app.murmur.core.net

/**
 * Dependency-free sanity checks for the packet code. Call [run] from a debug hook or a scratch
 * JVM main; it returns the list of failed check names (empty = all good). Never throws.
 */
object NetSelfCheck {

    fun run(): List<String> {
        val failed = ArrayList<String>()
        fun check(name: String, f: () -> Boolean) {
            val ok = try { f() } catch (e: Throwable) { false }
            if (!ok) failed += name
        }

        val a4 = Packets.parseIp("10.111.0.2")!!
        val b4 = Packets.parseIp("93.184.216.34")!!
        val a6 = Packets.parseIp("fd00:6d75::2")!!
        val b6 = Packets.parseIp("2606:4700:4700::1111")!!

        check("ip literal round-trip") {
            Packets.ipToString(a4) == "10.111.0.2" && Packets.ipToString(a6) == "fd00:6d75::2" &&
                Packets.ipToString(b6) == "2606:4700:4700::1111" && Packets.parseIp("example.com") == null &&
                Packets.parseIp("256.1.1.1") == null && Packets.ipToString(Packets.parseIp("::ffff:1.2.3.4")!!) == "::ffff:102:304"
        }

        check("rfc1071 checksum") {
            // Example from RFC 1071 section 3: words 0001 f203 f4f5 f6f7 sum to ddf2 -> checksum 220d.
            val b = byteArrayOf(0x00, 0x01, 0xf2.toByte(), 0x03, 0xf4.toByte(), 0xf5.toByte(), 0xf6.toByte(), 0xf7.toByte())
            Packets.fold(Packets.sumWords(b, 0, b.size)) == 0x220d
        }

        check("tcp v4 build/parse") {
            val data = "hello".toByteArray()
            val pkt = Packets.buildTcp(4, a4, b4, 40000, 443, 123456, 654321, TCP_ACK or TCP_PSH, 65535, data, 0, data.size)
            val p = Packets.parse(pkt, pkt.size)!!
            Packets.verify(p) && p.srcPort == 40000 && p.dstPort == 443 && p.tcpSeq == 123456 && p.tcpAck == 654321 &&
                p.has(TCP_PSH) && p.payloadLength == 5 && String(p.buf, p.payloadOffset, p.payloadLength) == "hello"
        }

        check("tcp v6 syn-ack mss") {
            val pkt = Packets.buildTcp(6, b6, a6, 443, 40000, -5, 7, TCP_SYN or TCP_ACK, 1000, mss = 1400)
            val p = Packets.parse(pkt, pkt.size)!!
            Packets.verify(p) && p.tcpMss == 1400 && p.has(TCP_SYN) && p.tcpSeq == -5 && p.ipVersion == 6
        }

        check("udp build/parse both families") {
            val d = ByteArray(300) { it.toByte() }
            listOf(4 to (a4 to b4), 6 to (a6 to b6)).all { (v, ab) ->
                val pkt = Packets.buildUdp(v, ab.first, ab.second, 5353, 53, d, 10, 200)
                val p = Packets.parse(pkt, pkt.size)!!
                Packets.verify(p) && p.payloadLength == 200 && p.buf[p.payloadOffset] == 10.toByte()
            }
        }

        check("rst for syn") {
            val syn = Packets.parse(Packets.buildTcp(4, a4, b4, 40000, 80, 1000, 0, TCP_SYN, 65535), 40)!!
            val rst = Packets.parse(Packets.buildRstFor(syn).let { it }, 40)!!
            rst.has(TCP_RST) && rst.tcpAck == 1001 && rst.srcPort == 80 && rst.dstPort == 40000 && Packets.verify(rst)
        }

        check("dns question + blocked answer") {
            val q = Dns.buildQuery(0x1234, "Tracker.Example.com", Dns.TYPE_A)
            val qq = Dns.parseQuestion(q, 0, q.size)!!
            val resp = Dns.buildBlockedResponse(q, 0, qq, nxdomain = false)
            val r = Dns.parseResponse(resp, 0, resp.size)!!
            qq.name == "tracker.example.com" && qq.id == 0x1234 && r.rcode == 0 && r.answers.size == 1 &&
                r.answers[0].address!!.all { it.toInt() == 0 } && r.question!!.name == "tracker.example.com"
        }

        check("dns nxdomain") {
            val q = Dns.buildQuery(7, "ads.example", Dns.TYPE_AAAA)
            val resp = Dns.buildBlockedResponse(q, 0, Dns.parseQuestion(q, 0, q.size)!!, nxdomain = true)
            val r = Dns.parseResponse(resp, 0, resp.size)!!
            r.rcode == Dns.RCODE_NXDOMAIN && r.answers.isEmpty()
        }

        check("tls sni") {
            val hello = sampleClientHello("api.example.org")
            val h = Sniff.tcpClientHello(hello, hello.size, 443)
            h is Sniff.Hint.Found && h.host == "api.example.org" && h.l7 == "HTTPS" &&
                Sniff.tcpClientHello(hello, 20, 443) == Sniff.Hint.NeedMore
        }

        check("http host") {
            val req = "GET / HTTP/1.1\r\nUser-Agent: x\r\nHost: Example.com:8080\r\n\r\n".toByteArray()
            val h = Sniff.tcpClientHello(req, req.size, 80)
            h is Sniff.Hint.Found && h.host == "example.com" && h.l7 == "HTTP"
        }

        check("proc net line") {
            val line = "   0: 0200000A:9C40 22D8B85D:01BB 01 00000000:00000000 00:00000000 00000000 10123        0 12345 1"
            OwnerResolver.parseProcLineForTest(line) == Triple(40000, 443, 10123)
        }

        return failed
    }

    /** Minimal but well-formed TLS 1.2-style ClientHello carrying one SNI entry. */
    fun sampleClientHello(host: String): ByteArray {
        val name = host.toByteArray()
        val sniExt = ByteArray(4 + 2 + 3 + name.size)
        put16(sniExt, 0, 0); put16(sniExt, 2, 2 + 3 + name.size)
        put16(sniExt, 4, 3 + name.size); sniExt[6] = 0; put16(sniExt, 7, name.size)
        System.arraycopy(name, 0, sniExt, 9, name.size)
        val body = ArrayList<Byte>()
        fun add(vararg b: Int) = b.forEach { body.add(it.toByte()) }
        add(0x03, 0x03); repeat(32) { add(0) } // version + random
        add(0) // session id
        add(0, 2, 0x13, 0x01) // cipher suites
        add(1, 0) // compression
        add(sniExt.size ushr 8, sniExt.size and 0xFF)
        sniExt.forEach { body.add(it) }
        val hs = ByteArray(4 + body.size)
        hs[0] = 1; hs[1] = 0; put16(hs, 2, body.size)
        body.forEachIndexed { i, b -> hs[4 + i] = b }
        val rec = ByteArray(5 + hs.size)
        rec[0] = 0x16; rec[1] = 3; rec[2] = 1; put16(rec, 3, hs.size)
        System.arraycopy(hs, 0, rec, 5, hs.size)
        return rec
    }
}
