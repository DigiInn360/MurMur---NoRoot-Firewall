package app.murmur.core.settings

/** Public resolvers offered in Settings. Plain-DNS IPv4 addresses (what the engine forwards to). */
object DnsPresets {
    data class Preset(val id: String, val name: String, val ip: String, val note: String)

    val ALL = listOf(
        Preset("cloudflare", "Cloudflare", "1.1.1.1", "Fast, no filtering"),
        Preset("quad9", "Quad9", "9.9.9.9", "Blocks known malicious domains"),
        Preset("google", "Google Public DNS", "8.8.8.8", "No filtering"),
        Preset("adguard", "AdGuard DNS", "94.140.14.14", "Blocks ads and trackers"),
    )

    const val DEFAULT = "1.1.1.1"

    fun presetFor(ip: String): Preset? = ALL.firstOrNull { it.ip == ip }

    private val ipv4 = Regex("""^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$""")

    /**
     * Literal, usable IPv4 unicast address (the engine's DNS path is IPv4). Pure string check:
     * never resolves a hostname. Rejects 0.x, loopback, multicast and broadcast.
     */
    fun isValidIp(s: String): Boolean {
        val v = s.trim()
        if (!ipv4.matches(v)) return false
        val first = v.substringBefore('.').toInt()
        return first != 0 && first != 127 && first < 224
    }
}

/** External links. Murmur is an open-source DigiInn360 project. */
object MurmurLinks {
    const val SITE = "https://digiinn360.com"
    const val SOURCE = "https://github.com/DigiInn360/MurMur---NoRoot-Firewall"
    const val PRIVACY_POLICY = "$SOURCE/blob/main/PRIVACY.md"
    const val CONTACT_EMAIL = "business@digiinn360.com"
}
