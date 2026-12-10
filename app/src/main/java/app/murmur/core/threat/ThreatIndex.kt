package app.murmur.core.threat

import java.io.BufferedReader
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Compact, immutable lookup structure for one list.
 *
 * Memory: domains are stored as 64-bit hashes in a sorted LongArray (8 bytes per rule instead
 * of ~80 for a String in a HashSet), so even the 150k-entry ads list costs about 1.2 MB.
 * A false positive needs a 64-bit collision against a list entry: roughly 1 in 10^14 per lookup.
 * IPv4 addresses and CIDR ranges are stored as unsigned values in sorted LongArrays.
 * IPv6 (rare in these lists) stays as a small normalised String set.
 */
class ThreatIndex private constructor(
    private val domainHashes: LongArray,
    private val v4: LongArray,
    private val rangeStart: LongArray,
    private val rangeEnd: LongArray,
    private val v6: Set<String>,
) {
    val ruleCount: Int get() = domainHashes.size + v4.size + rangeStart.size + v6.size

    fun hasDomainHash(h: Long): Boolean = domainHashes.isNotEmpty() && domainHashes.binarySearch(h) >= 0

    /** [ip] is an unsigned IPv4 value. Returns the matching rule text or null. */
    fun matchV4(ip: Long): String? {
        if (v4.isNotEmpty() && v4.binarySearch(ip) >= 0) return IpCodec.v4ToString(ip)
        if (rangeStart.isEmpty()) return null
        var lo = 0
        var hi = rangeStart.size - 1
        var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (rangeStart[mid] <= ip) { best = mid; lo = mid + 1 } else hi = mid - 1
        }
        return if (best >= 0 && ip <= rangeEnd[best]) rangeText(rangeStart[best], rangeEnd[best]) else null
    }

    fun hasV6(normalised: String): Boolean = normalised in v6

    private fun rangeText(start: Long, end: Long): String {
        val size = end - start + 1
        val prefix = 32 - (63 - java.lang.Long.numberOfLeadingZeros(size))
        return "${IpCodec.v4ToString(start)}/$prefix"
    }

    companion object {
        val EMPTY = ThreatIndex(LongArray(0), LongArray(0), LongArray(0), LongArray(0), emptySet())

        fun ofDomains(domains: Collection<String>): ThreatIndex {
            val b = Builder()
            domains.forEach { b.addDomain(it) }
            return b.build()
        }

        /**
         * Parses hosts files ("0.0.0.0 example.com"), plain domain lists, adblock-style
         * "||example.com^", plain IPs, CIDR ranges and Spamhaus "1.2.3.0/24 ; SBL123".
         * Comments (#, !, ;) and junk entries are skipped.
         */
        fun parse(reader: BufferedReader): ThreatIndex {
            val b = Builder()
            while (true) {
                val raw = reader.readLine() ?: break
                b.addLine(raw)
            }
            return b.build()
        }
    }

    private class Builder {
        private var hashes = LongArray(1024)
        private var nHashes = 0
        private var ips = LongArray(64)
        private var nIps = 0
        private val ranges = ArrayList<LongArray>()
        private val v6 = HashSet<String>()

        fun addLine(raw: String) {
            var line = raw.trim()
            if (line.isEmpty() || line[0] == '#' || line[0] == '!' || line[0] == ';' || line[0] == '[') return
            val cut = line.indexOfAny(charArrayOf('#', ';'))
            if (cut >= 0) line = line.substring(0, cut).trim()
            if (line.isEmpty()) return
            val tokens = line.split(' ', '\t').filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return
            val first = tokens[0]
            if (tokens.size >= 2 && isSinkhole(first)) {
                // hosts format: every token after the address is a host name
                for (i in 1 until tokens.size) addDomain(tokens[i])
                return
            }
            addIndicator(first)
        }

        private fun isSinkhole(s: String) =
            s == "0.0.0.0" || s == "127.0.0.1" || s == "::" || s == "::1" || s == "0:0:0:0:0:0:0:0"

        private fun addIndicator(token: String) {
            val slash = token.indexOf('/')
            if (slash > 0) {
                val base = IpCodec.parseV4(token.substring(0, slash)) ?: return
                val prefix = token.substring(slash + 1).toIntOrNull() ?: return
                if (prefix !in 0..32) return
                if (prefix == 32) { addIp(base); return }
                val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
                val start = base and mask
                ranges += longArrayOf(start, start or (mask.inv() and 0xFFFFFFFFL))
                return
            }
            IpCodec.parseV4(token)?.let { addIp(it); return }
            if (token.contains(':')) {
                IpCodec.normaliseV6(token)?.let { v6 += it }
                return
            }
            addDomain(token)
        }

        private fun addIp(v: Long) {
            if (nIps == ips.size) ips = ips.copyOf(ips.size * 2)
            ips[nIps++] = v
        }

        fun addDomain(token: String) {
            var d = token.trim().lowercase()
            if (d.startsWith("||")) d = d.substring(2)
            if (d.startsWith("*.")) d = d.substring(2)
            if (d.startsWith(".")) d = d.substring(1)
            d = d.trimEnd('^', '.', '|')
            if (d.length < 4 || d.length > 253 || '.' !in d) return
            if (d in JUNK) return
            for (ch in d) {
                if (!(ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '-' || ch == '_')) return
            }
            if (IpCodec.parseV4(d) != null) { addIndicator(d); return }
            if (nHashes == hashes.size) hashes = hashes.copyOf(hashes.size * 2)
            hashes[nHashes++] = DomainHash.of(d, 0, d.length)
        }

        fun build(): ThreatIndex {
            val h = dedupe(hashes, nHashes)
            val ip = dedupe(ips, nIps)
            ranges.sortBy { it[0] }
            // merge overlapping ranges so a single binary search answers membership
            val starts = ArrayList<Long>(ranges.size)
            val ends = ArrayList<Long>(ranges.size)
            for (r in ranges) {
                if (ends.isNotEmpty() && r[0] <= ends.last() + 1) {
                    if (r[1] > ends.last()) ends[ends.size - 1] = r[1]
                } else { starts += r[0]; ends += r[1] }
            }
            return ThreatIndex(h, ip, starts.toLongArray(), ends.toLongArray(), v6.toSet())
        }

        private fun dedupe(a: LongArray, n: Int): LongArray {
            if (n == 0) return LongArray(0)
            val s = a.copyOf(n)
            s.sort()
            var w = 1
            for (i in 1 until n) if (s[i] != s[w - 1]) s[w++] = s[i]
            return if (w == n) s else s.copyOf(w)
        }

        companion object {
            val JUNK = setOf(
                "localhost", "localhost.localdomain", "local", "broadcasthost",
                "ip6-localhost", "ip6-loopback", "ip6-localnet", "ip6-mcastprefix",
                "ip6-allnodes", "ip6-allrouters", "ip6-allhosts", "0.0.0.0",
            )
        }
    }
}

/** 64-bit FNV-1a with a SplitMix64 finaliser; hashes a substring without allocating. */
object DomainHash {
    fun of(s: CharSequence, start: Int, end: Int): Long {
        var h = -0x340d631b7bdddcdbL // FNV offset basis 0xcbf29ce484222325
        for (i in start until end) {
            h = h xor s[i].code.toLong()
            h *= 0x100000001b3L
        }
        var z = h
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
}

object IpCodec {
    /** Strict dotted-quad parse to an unsigned value; no DNS, no allocation beyond the loop. */
    fun parseV4(s: String): Long? {
        if (s.length < 7 || s.length > 15) return null
        var result = 0L
        var part = -1
        var dots = 0
        for (ch in s) {
            if (ch == '.') {
                if (part < 0) return null
                result = (result shl 8) or part.toLong()
                part = -1
                dots++
            } else if (ch in '0'..'9') {
                part = if (part < 0) ch - '0' else part * 10 + (ch - '0')
                if (part > 255) return null
            } else return null
        }
        if (dots != 3 || part < 0) return null
        return (result shl 8) or part.toLong()
    }

    fun v4ToString(v: Long): String =
        "${(v shr 24) and 255}.${(v shr 16) and 255}.${(v shr 8) and 255}.${v and 255}"

    /** Canonical IPv6 text, only for literals (InetAddress never does DNS for a literal with ':'). */
    fun normaliseV6(s: String): String? {
        if (!s.contains(':')) return null
        for (ch in s) if (!(ch.isLetterOrDigit() || ch == ':' || ch == '.' || ch == '%')) return null
        return try {
            (InetAddress.getByName(s.substringBefore('%')) as? Inet6Address)?.hostAddress?.lowercase()
        } catch (_: Exception) { null }
    }
}
