package app.murmur.core.net

/** Minimal DNS wire-format reader/writer: questions, A/AAAA/CNAME answers, synthetic block replies. */
object Dns {
    const val TYPE_A = 1
    const val TYPE_CNAME = 5
    const val TYPE_AAAA = 28
    const val RCODE_NXDOMAIN = 3

    class Question(val name: String, val type: Int, val id: Int, /** Offset just past the question section. */ val end: Int)

    class Answer(val name: String, val type: Int, val ttl: Int, val address: ByteArray?, val cname: String?)

    class Response(val question: Question?, val rcode: Int, val answers: List<Answer>)

    /** Reads a (possibly compressed) name at [start]. Returns name and offset after it in the original stream. */
    private fun readName(b: ByteArray, off: Int, len: Int, start: Int): Pair<String, Int>? {
        val sb = StringBuilder()
        var pos = start
        var after = -1
        var jumps = 0
        while (true) {
            if (pos >= off + len) return null
            val l = u8(b, pos)
            when {
                l == 0 -> { pos++; break }
                (l and 0xC0) == 0xC0 -> {
                    if (pos + 1 >= off + len) return null
                    if (after < 0) after = pos + 2
                    pos = off + (((l and 0x3F) shl 8) or u8(b, pos + 1))
                    if (++jumps > 32) return null
                }
                (l and 0xC0) != 0 -> return null
                else -> {
                    if (pos + 1 + l > off + len) return null
                    if (sb.isNotEmpty()) sb.append('.')
                    for (k in 1..l) {
                        val c = u8(b, pos + k)
                        sb.append(if (c in 0x21..0x7E) c.toChar().lowercaseChar() else '?')
                    }
                    pos += 1 + l
                    if (sb.length > 255) return null
                }
            }
        }
        return sb.toString() to (if (after >= 0) after else pos)
    }

    /** Parses the first question of a DNS message in b[off, off+len). */
    fun parseQuestion(b: ByteArray, off: Int, len: Int): Question? {
        if (len < 12) return null
        if (u16(b, off + 4) < 1) return null
        val (name, p) = readName(b, off, len, off + 12) ?: return null
        if (p + 4 > off + len) return null
        return Question(name, u16(b, p), u16(b, off), p + 4 - off)
    }

    fun parseResponse(b: ByteArray, off: Int, len: Int): Response? {
        if (len < 12) return null
        val flags = u16(b, off + 2)
        if ((flags and 0x8000) == 0) return null // not a response
        val qd = u16(b, off + 4)
        val an = u16(b, off + 6)
        var p = off + 12
        var question: Question? = null
        for (i in 0 until qd) {
            val (name, after) = readName(b, off, len, p) ?: return null
            if (after + 4 > off + len) return null
            if (i == 0) question = Question(name, u16(b, after), u16(b, off), after + 4 - off)
            p = after + 4
        }
        val answers = ArrayList<Answer>(minOf(an, 32))
        for (i in 0 until minOf(an, 64)) {
            val (name, after) = readName(b, off, len, p) ?: break
            if (after + 10 > off + len) break
            val type = u16(b, after)
            val ttl = s32(b, after + 4)
            val rdlen = u16(b, after + 8)
            val rd = after + 10
            if (rd + rdlen > off + len) break
            when {
                type == TYPE_A && rdlen == 4 -> answers += Answer(name, type, ttl, b.copyOfRange(rd, rd + 4), null)
                type == TYPE_AAAA && rdlen == 16 -> answers += Answer(name, type, ttl, b.copyOfRange(rd, rd + 16), null)
                type == TYPE_CNAME -> answers += Answer(name, type, ttl, null, readName(b, off, len, rd)?.first)
            }
            p = rd + rdlen
        }
        return Response(question, flags and 0x0F, answers)
    }

    /**
     * Builds a local answer for a refused query: A -> 0.0.0.0, AAAA -> ::, anything else (or when
     * [nxdomain] is true) -> NXDOMAIN. The question is copied verbatim from the query.
     */
    fun buildBlockedResponse(query: ByteArray, off: Int, q: Question, nxdomain: Boolean): ByteArray {
        val qEnd = q.end
        val addrLen = when {
            nxdomain -> 0
            q.type == TYPE_A -> 4
            q.type == TYPE_AAAA -> 16
            else -> 0
        }
        val answerLen = if (addrLen > 0) 12 + addrLen else 0
        val out = ByteArray(qEnd + answerLen)
        System.arraycopy(query, off, out, 0, qEnd)
        val qFlags = u16(query, off + 2)
        val rd = qFlags and 0x0100
        val opcode = qFlags and 0x7800
        val rcode = if (addrLen > 0) 0 else RCODE_NXDOMAIN
        put16(out, 2, 0x8000 or opcode or rd or 0x0080 or rcode) // QR, RA
        put16(out, 4, 1)
        put16(out, 6, if (addrLen > 0) 1 else 0)
        put16(out, 8, 0)
        put16(out, 10, 0)
        if (addrLen > 0) {
            var p = qEnd
            put16(out, p, 0xC00C); p += 2
            put16(out, p, q.type); p += 2
            put16(out, p, 1); p += 2
            put32(out, p, 60); p += 4
            put16(out, p, addrLen) // address bytes stay zero
        }
        return out
    }

    /** Builds a standard query (used by self-checks). */
    fun buildQuery(id: Int, name: String, type: Int): ByteArray {
        val labels = name.split('.').filter { it.isNotEmpty() }
        val out = ByteArray(12 + labels.sumOf { it.length + 1 } + 1 + 4)
        put16(out, 0, id); put16(out, 2, 0x0100); put16(out, 4, 1)
        var p = 12
        for (l in labels) {
            out[p++] = l.length.toByte()
            for (c in l) out[p++] = c.code.toByte()
        }
        out[p++] = 0
        put16(out, p, type); put16(out, p + 2, 1)
        return out
    }
}
