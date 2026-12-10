package app.murmur.core.threat

/** What a list is about. Drives the plain-language explanation next to it. */
enum class ListCategory { TEST, MALWARE, PHISHING, BOTNET, COMPROMISED_IP, ADS_TRACKERS }

/**
 * One public blocklist Murmur knows how to fetch. [name] is shown verbatim on every match
 * (Principle 4: a threat flag always states its source).
 */
data class ThreatListDef(
    val id: String,
    val name: String,
    val description: String,
    val category: ListCategory,
    /** HTTPS source; null for the built-in list. */
    val url: String?,
    val defaultEnabled: Boolean,
    /** Publisher's home page, shown in Pro mode. */
    val homepage: String? = null,
)

object ThreatLists {
    const val BUILT_IN_ID = "builtin"

    /**
     * Domains that blocker and security vendors publish specifically so people can test
     * their protection. Safe to visit, never real threats. They let detection work offline
     * and let the user prove the shield works without touching anything dangerous.
     */
    val builtInDomains: List<String> = listOf(
        "internetbadguys.com",          // OpenDNS / Cisco Umbrella phishing test page
        "examplemalwaredomain.com",     // OpenDNS / Cisco Umbrella malware test page
        "testsafebrowsing.appspot.com", // Google Safe Browsing test pages
        "malware.wicar.org",            // WICAR browser-exploit test site
        "malware.testcategory.com",     // vendor category-filter test host
        "phishing.testcategory.com",    // vendor category-filter test host
    )

    /** Ordered by precedence: when two lists match, the more specific threat wins. */
    val all: List<ThreatListDef> = listOf(
        ThreatListDef(
            id = BUILT_IN_ID,
            name = "Built-in test list",
            description = "A handful of harmless test domains that security vendors publish so you can check a blocker works. Ships with the app; never needs downloading.",
            category = ListCategory.TEST,
            url = null,
            defaultEnabled = true,
        ),
        ThreatListDef(
            id = "urlhaus",
            name = "URLhaus malware hosts",
            description = "Hosts currently spreading malware, tracked by abuse.ch.",
            category = ListCategory.MALWARE,
            // abuse.ch retired the hostfile endpoint (HTTP 410); malware-filter publishes the same URLhaus data as a hosts file.
            url = "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-hosts.txt",
            defaultEnabled = true,
            homepage = "https://urlhaus.abuse.ch",
        ),
        ThreatListDef(
            id = "phishing_army",
            name = "Phishing Army",
            description = "Domains that imitate banks, shops and logins to steal passwords.",
            category = ListCategory.PHISHING,
            url = "https://phishing.army/download/phishing_army_blocklist.txt",
            defaultEnabled = true,
            homepage = "https://phishing.army",
        ),
        ThreatListDef(
            id = "feodo",
            name = "Feodo Tracker botnet servers",
            description = "Servers that remote-control infected devices (botnet command and control), tracked by abuse.ch.",
            category = ListCategory.BOTNET,
            url = "https://feodotracker.abuse.ch/downloads/ipblocklist.txt",
            defaultEnabled = true,
            homepage = "https://feodotracker.abuse.ch",
        ),
        ThreatListDef(
            id = "et_compromised",
            name = "Emerging Threats compromised IPs",
            description = "Internet addresses of machines known to be hacked and used for attacks.",
            category = ListCategory.COMPROMISED_IP,
            url = "https://rules.emergingthreats.net/blockrules/compromised-ips.txt",
            defaultEnabled = true,
            homepage = "https://rules.emergingthreats.net",
        ),
        ThreatListDef(
            id = "spamhaus_drop",
            name = "Spamhaus DROP networks",
            description = "Whole address ranges hijacked or run by criminals. Off by default.",
            category = ListCategory.COMPROMISED_IP,
            url = "https://www.spamhaus.org/drop/drop.txt",
            defaultEnabled = false,
            homepage = "https://www.spamhaus.org/drop/",
        ),
        ThreatListDef(
            id = "stevenblack",
            name = "StevenBlack ads and trackers",
            description = "Large community list of ad and tracking domains. Off by default: when on, ads and trackers are flagged and cancelled like threats.",
            category = ListCategory.ADS_TRACKERS,
            url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
            defaultEnabled = false,
            homepage = "https://github.com/StevenBlack/hosts",
        ),
    )

    fun byId(id: String): ThreatListDef? = all.firstOrNull { it.id == id }
}
