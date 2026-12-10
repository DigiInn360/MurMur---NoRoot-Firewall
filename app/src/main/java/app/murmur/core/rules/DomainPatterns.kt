package app.murmur.core.rules

/**
 * Parsing and matching for domain rules.
 *
 * Rule forms:
 *  - `ads.example.com`   exact: matches only that host.
 *  - `*.example.com`     wildcard: matches example.com and every host under it
 *                        (a.example.com, a.b.example.com), never "badexample.com".
 */
object DomainPatterns {

    private const val WILD = "*."
    private val LABEL = Regex("^[a-z0-9_]([a-z0-9_-]{0,61}[a-z0-9_])?$")
    private val SINK_IPS = setOf("0.0.0.0", "127.0.0.1", "::", "::1", "0", "255.255.255.255")
    private val IGNORED_HOSTS = setOf("localhost", "localhost.localdomain", "local", "broadcasthost", "ip6-localhost", "ip6-loopback", "0.0.0.0")

    /**
     * Turns what a person typed or pasted into a stored rule, or null if it is not a domain.
     * Accepts URLs, adblock "||host^" lines, leading dots, trailing dots and any case.
     */
    fun normalize(input: String): String? {
        var s = input.trim().lowercase()
        if (s.isEmpty()) return null
        s = s.removePrefix("||").removeSuffix("^")
        s.indexOf("://").takeIf { it >= 0 }?.let { s = s.substring(it + 3) }
        s = s.substringBefore('/').substringBefore('?').substringBefore('#')
        if (s.count { it == ':' } == 1) s = s.substringBefore(':') // host:port
        s = s.trimEnd('.')
        var wildcard = false
        when {
            s.startsWith(WILD) -> { wildcard = true; s = s.removePrefix(WILD) }
            s.startsWith(".") -> { wildcard = true; s = s.trimStart('.') }
        }
        if (s.isEmpty() || s.length > 253) return null
        val labels = s.split('.')
        if (labels.any { !LABEL.matches(it) }) return null
        if (!wildcard && labels.size < 2) return null
        if (!wildcard && s in IGNORED_HOSTS) return null
        return if (wildcard) WILD + s else s
    }

    fun isWildcard(rule: String) = rule.startsWith(WILD)

    /** The suffix a wildcard rule protects ("*.example.com" -> "example.com"). */
    fun suffixOf(rule: String) = rule.removePrefix(WILD)

    /**
     * Parses a pasted list: plain domains, hosts-file lines ("0.0.0.0 ads.example.com"),
     * adblock-style "||host^", with "#" and "!" comments. Returns valid rules and the count of
     * lines that were not comments but could not be read.
     */
    fun parseList(text: String): Pair<List<String>, Int> {
        val out = LinkedHashSet<String>()
        var invalid = 0
        text.lineSequence().forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return@forEach
            val tokens = line.split(Regex("[\\s,;]+")).filter { it.isNotEmpty() }
            val hosts = if (tokens.size > 1 && tokens[0] in SINK_IPS) tokens.drop(1) else tokens
            hosts.forEach { h ->
                if (h.lowercase() in IGNORED_HOSTS) return@forEach
                val n = normalize(h)
                if (n != null) out += n else invalid++
            }
        }
        return out.toList() to invalid
    }

    /**
     * Matches [domain] against an exact set and a wildcard-suffix set by walking label
     * boundaries right-to-left of each dot. O(number of labels).
     */
    fun matches(domain: String, exact: Set<String>, suffixes: Set<String>): Boolean {
        var d = domain
        if (d.isEmpty()) return false
        if (d[d.length - 1] == '.') d = d.substring(0, d.length - 1)
        if (d.any { it in 'A'..'Z' }) d = d.lowercase()
        if (d in exact) return true
        if (suffixes.isEmpty()) return false
        var start = 0
        while (true) {
            if (d.regionMatchesSuffixIn(start, suffixes)) return true
            val dot = d.indexOf('.', start)
            if (dot < 0) return false
            start = dot + 1
        }
    }

    private fun String.regionMatchesSuffixIn(start: Int, suffixes: Set<String>): Boolean =
        (if (start == 0) this else substring(start)) in suffixes
}

/** Stored rules (exact or wildcard) that cover [domain]; most specific first. */
fun DomainPatterns.rulesCovering(domain: String, rules: Set<String>): List<String> {
    val d = domain.trimEnd('.').lowercase()
    val out = ArrayList<String>(2)
    if (d in rules) out += d
    var start = 0
    while (true) {
        val suffix = if (start == 0) d else d.substring(start)
        if ("*.$suffix" in rules) out += "*.$suffix"
        val dot = d.indexOf('.', start)
        if (dot < 0) break
        start = dot + 1
    }
    return out
}
