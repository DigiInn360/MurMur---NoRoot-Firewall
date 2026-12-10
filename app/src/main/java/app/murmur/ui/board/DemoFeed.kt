package app.murmur.ui.board

import app.murmur.BuildConfig
import app.murmur.core.model.BlockReason
import app.murmur.core.model.CapturePhase
import app.murmur.core.model.CaptureState
import app.murmur.core.model.ConnStatus
import app.murmur.core.model.Connection
import app.murmur.core.model.ConnectionStore
import app.murmur.core.model.FirewallRules
import app.murmur.core.model.IndicatorKind
import app.murmur.core.model.Proto
import app.murmur.core.model.ThreatMatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

/**
 * DEBUG ONLY. Synthetic connection feed so the board can be reviewed before the capture
 * engine lands. Shown in the UI with a "Demo data" badge. Never started in release builds
 * (every entry point checks BuildConfig.DEBUG), and its rules are a private in-memory copy,
 * so blocking a demo row never touches the real firewall.
 * Threat hits use the reserved ".example" TLD and a list named as synthetic (Principle 4).
 */
internal object DemoFeed : ConnectionStore {
    private const val CAP = 400
    private const val THREAT_LIST = "Demo threat list (synthetic)"

    private val lock = Any()
    private val byId = LinkedHashMap<Long, Connection>()
    private val ends = HashMap<Long, Long>()
    private var nextId = -1L
    private var created = 0
    private var blocked = 0
    private var threats = 0
    private var sent = 0L
    private var recv = 0L
    private var startedAt = 0L
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _connections = MutableStateFlow<List<Connection>>(emptyList())
    private val _state = MutableStateFlow(CaptureState())
    override val connections: StateFlow<List<Connection>> = _connections
    override val state: StateFlow<CaptureState> = _state
    override fun get(id: Long): Connection? = synchronized(lock) { byId[id] }
    override fun clear() = synchronized(lock) { byId.clear(); ends.clear(); publish() }

    val rules = DemoRules()

    val running: Boolean get() = job?.isActive == true

    fun start() {
        if (!BuildConfig.DEBUG || running) return
        synchronized(lock) {
            if (startedAt == 0L) {
                startedAt = System.currentTimeMillis() - 47 * 60_000L
                val now = System.currentTimeMillis()
                repeat(28) { i -> spawn(now - (28 - i) * 9_000L - Random.nextLong(4_000), settled = true) }
            }
        }
        job = scope.launch {
            while (isActive) {
                delay(Random.nextLong(450, 1600))
                synchronized(lock) {
                    tick()
                    if (Random.nextFloat() < 0.8f) spawn(System.currentTimeMillis(), settled = false)
                    publish()
                }
            }
        }
        synchronized(lock) { publish() }
    }

    fun stop() {
        job?.cancel(); job = null
        synchronized(lock) {
            val now = System.currentTimeMillis()
            byId.replaceAll { _, c -> if (c.status == ConnStatus.ACTIVE) c.copy(status = ConnStatus.CLOSED, lastSeen = now) else c }
            publish()
        }
    }

    /** Pause/resume generation only (the FAB in demo mode). */
    fun toggleRunning() { if (running) stop() else start() }

    private fun publish() {
        _connections.value = byId.values.sortedByDescending { it.firstSeen }.take(CAP)
        _state.value = CaptureState(
            phase = if (job != null) CapturePhase.RUNNING else CapturePhase.STOPPED,
            startedAt = if (job != null) startedAt else null,
            bytesSent = sent, bytesRecv = recv,
            connections = created, blocked = blocked, threats = threats,
        )
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val updates = ArrayList<Connection>()
        for (c in byId.values) {
            if (c.status != ConnStatus.ACTIVE) continue
            val end = ends[c.id] ?: now
            val up = Random.nextLong(40, 2_400)
            val down = if (c.l7 == "HTTPS" || c.l7 == "QUIC") Random.nextLong(200, 90_000) else Random.nextLong(40, 3_000)
            sent += up; recv += down
            updates += c.copy(
                bytesSent = c.bytesSent + up, bytesRecv = c.bytesRecv + down,
                pktsSent = c.pktsSent + 1 + up / 1400, pktsRecv = c.pktsRecv + 1 + down / 1400,
                lastSeen = now,
                status = if (now >= end) ConnStatus.CLOSED else ConnStatus.ACTIVE,
            )
        }
        for (u in updates) byId[u.id] = u
        if (byId.size > CAP) {
            val drop = byId.values.sortedBy { it.firstSeen }.take(byId.size - CAP).map { it.id }
            drop.forEach { byId.remove(it); ends.remove(it) }
        }
    }

    private fun spawn(at: Long, settled: Boolean) {
        val app = APPS.random()
        val d = app.dests.random()
        val id = nextId--
        created++
        val threat = d.threat?.let { ThreatMatch(THREAT_LIST, it, IndicatorKind.DOMAIN) }
        val reason = when {
            rules.isAppBlocked(app.pkg) -> BlockReason.APP_RULE
            d.domain != null && rules.isDomainBlocked(d.domain) -> BlockReason.DOMAIN_RULE
            threat != null && d.blockThreat -> BlockReason.THREAT
            else -> null
        }
        if (threat != null) threats++
        val v6 = d.ip.contains(':')
        val base = Connection(
            id = id, uid = app.uid, packageName = app.pkg, appLabel = app.label,
            proto = d.proto, ipVersion = if (v6) 6 else 4,
            srcIp = if (v6) "fd00:2:fd00:1::1" else "10.215.173.1",
            srcPort = Random.nextInt(32_768, 60_999),
            dstIp = d.ip, dstPort = d.port, domain = d.domain, l7 = d.l7, countryCode = d.cc,
            firstSeen = at, lastSeen = at,
            bytesSent = 0, bytesRecv = 0, pktsSent = 0, pktsRecv = 0,
            status = ConnStatus.ACTIVE, threat = threat,
            payloadHead = payloadFor(d),
        )
        val c = if (reason != null) {
            blocked++
            val p = (base.payloadHead?.size ?: 60).toLong()
            sent += p
            base.copy(status = ConnStatus.BLOCKED, blockReason = reason, bytesSent = p, pktsSent = 1)
        } else if (settled) {
            val up = Random.nextLong(300, 40_000); val down = Random.nextLong(500, 900_000)
            sent += up; recv += down
            base.copy(
                status = if (Random.nextFloat() < 0.25f) ConnStatus.ACTIVE else ConnStatus.CLOSED,
                lastSeen = at + Random.nextLong(200, 30_000),
                bytesSent = up, bytesRecv = down, pktsSent = 1 + up / 1200, pktsRecv = 1 + down / 1400,
            )
        } else base
        byId[id] = c
        ends[id] = at + if (d.l7 == "DNS" || d.l7 == "NTP") 400 else Random.nextLong(2_000, 45_000)
    }

    // ---- synthetic payloads (first outbound bytes) ----

    private fun payloadFor(d: Dest): ByteArray? = when (d.l7) {
        "HTTPS" -> clientHello(d.domain ?: d.ip)
        "HTTP" -> "GET / HTTP/1.1\r\nHost: ${d.domain ?: d.ip}\r\nUser-Agent: Dalvik/2.1.0 (Linux; U; Android 15)\r\nAccept-Encoding: gzip\r\nConnection: keep-alive\r\n\r\n".toByteArray()
        "DNS" -> dnsQuery(listOf("graph.instagram.com", "www.google.com", "api.openweathermap.org").random())
        "NTP" -> ByteArray(48).also { it[0] = 0x23 }
        "QUIC" -> byteArrayOf(0xC3.toByte(), 0, 0, 0, 1, 8) + Random.nextBytes(8) + byteArrayOf(0) + Random.nextBytes(80)
        else -> if (Random.nextBoolean()) Random.nextBytes(Random.nextInt(24, 96)) else null
    }?.let { if (it.size > 512) it.copyOf(512) else it }

    private fun clientHello(sni: String): ByteArray {
        val name = sni.toByteArray()
        val ext = byteArrayOf(0, 0) + u16(name.size + 5) + u16(name.size + 3) + byteArrayOf(0) + u16(name.size) + name
        val body = byteArrayOf(3, 3) + Random.nextBytes(32) + byteArrayOf(32) + Random.nextBytes(32) +
            byteArrayOf(0, 6, 0x13, 0x01, 0x13, 0x02, 0x13, 0x03, 1, 0) + u16(ext.size) + ext
        val hs = byteArrayOf(1, 0) + u16(body.size) + body
        return byteArrayOf(0x16, 3, 1) + u16(hs.size) + hs
    }

    private fun dnsQuery(name: String): ByteArray {
        val q = name.split('.').flatMap { listOf(it.length.toByte()) + it.toByteArray().toList() }.toByteArray()
        return Random.nextBytes(2) + byteArrayOf(1, 0, 0, 1, 0, 0, 0, 0, 0, 0) + q + byteArrayOf(0, 0, 1, 0, 1)
    }

    private fun u16(v: Int) = byteArrayOf((v shr 8 and 0xFF).toByte(), (v and 0xFF).toByte())

    // ---- synthetic world ----

    private class Dest(
        val domain: String?, val ip: String, val port: Int, val proto: Proto, val l7: String?, val cc: String?,
        val threat: String? = null, val blockThreat: Boolean = false,
    )
    private class DemoApp(val label: String, val pkg: String, val uid: Int, val dests: List<Dest>)

    private val APPS = listOf(
        DemoApp("Instagram", "com.instagram.android", 10123, listOf(
            Dest("graph.instagram.com", "157.240.221.174", 443, Proto.TCP, "HTTPS", "US"),
            Dest("scontent-lhr8-1.cdninstagram.com", "157.240.221.63", 443, Proto.TCP, "HTTPS", "GB"),
            Dest("i.instagram.com", "157.240.221.174", 443, Proto.UDP, "QUIC", "US"),
            Dest(null, "157.240.3.52", 443, Proto.TCP, "HTTPS", "IE"),
        )),
        DemoApp("Chrome", "com.android.chrome", 10088, listOf(
            Dest("www.google.com", "2607:f8b0:4004:c1b::64", 443, Proto.UDP, "QUIC", "US"),
            Dest("fonts.gstatic.com", "142.250.187.227", 443, Proto.TCP, "HTTPS", "US"),
            Dest("news.ycombinator.com", "209.216.230.207", 443, Proto.TCP, "HTTPS", "US"),
            Dest("example.org", "93.184.215.14", 80, Proto.TCP, "HTTP", "US"),
        )),
        DemoApp("Weather Now (demo)", "com.example.weathernow", 10201, listOf(
            Dest("api.openweathermap.org", "37.139.20.5", 443, Proto.TCP, "HTTPS", "DE"),
            Dest("beacon.adnet-demo.example", "203.0.113.24", 443, Proto.TCP, "HTTPS", "RU", threat = "adnet-demo.example", blockThreat = false),
            Dest("app-measurement.com", "142.250.180.14", 443, Proto.TCP, "HTTPS", "US"),
        )),
        DemoApp("Flashlight Pro (demo)", "com.example.flashlight", 10230, listOf(
            Dest("collect.torch-metrics.example", "198.51.100.77", 443, Proto.TCP, "HTTPS", "CN", threat = "torch-metrics.example", blockThreat = true),
            Dest("graph.facebook.com", "157.240.221.35", 443, Proto.TCP, "HTTPS", "IE"),
            Dest(null, "198.51.100.12", 8443, Proto.TCP, null, "CN"),
        )),
        DemoApp("Spotify", "com.spotify.music", 10150, listOf(
            Dest("spclient.wg.spotify.com", "35.186.224.25", 443, Proto.TCP, "HTTPS", "SE"),
            Dest("audio-ak-spotify-com.akamaized.net", "23.62.226.170", 443, Proto.TCP, "HTTPS", "NL"),
        )),
        DemoApp("Gmail", "com.google.android.gm", 10077, listOf(
            Dest("gmail.googleapis.com", "142.250.187.234", 443, Proto.TCP, "HTTPS", "US"),
            Dest("mail.google.com", "142.250.187.229", 443, Proto.UDP, "QUIC", "US"),
        )),
        DemoApp("Android System", "android", 1000, listOf(
            Dest("time.android.com", "216.239.35.4", 123, Proto.UDP, "NTP", "US"),
            Dest("connectivitycheck.gstatic.com", "142.250.200.3", 80, Proto.TCP, "HTTP", "US"),
            Dest("dns.google", "8.8.8.8", 53, Proto.UDP, "DNS", "US"),
        )),
        DemoApp("WhatsApp", "com.whatsapp", 10111, listOf(
            Dest("g.whatsapp.net", "157.240.221.60", 5222, Proto.TCP, null, "DE"),
            Dest("mmg.whatsapp.net", "157.240.221.60", 443, Proto.TCP, "HTTPS", "DE"),
        )),
    )
}

/** In-memory firewall used only by demo rows. */
internal class DemoRules : FirewallRules {
    private val _apps = MutableStateFlow<Set<String>>(emptySet())
    private val _domains = MutableStateFlow<Set<String>>(emptySet())
    private val _lockdown = MutableStateFlow(false)
    override val blockedApps: StateFlow<Set<String>> = _apps
    override val blockedDomains: StateFlow<Set<String>> = _domains
    override val lockdown: StateFlow<Boolean> = _lockdown
    override fun isAppBlocked(packageName: String?) = packageName != null && packageName in _apps.value
    override fun isDomainBlocked(domain: String?): Boolean {
        if (domain == null) return false
        return _domains.value.any { r ->
            if (r.startsWith("*.")) { val s = r.removePrefix("*."); domain == s || domain.endsWith(".$s") } else r == domain
        }
    }
    override fun setAppBlocked(packageName: String, blocked: Boolean) { _apps.value = if (blocked) _apps.value + packageName else _apps.value - packageName }
    override fun setDomainBlocked(domain: String, blocked: Boolean) { _domains.value = if (blocked) _domains.value + domain else _domains.value - domain }
    override fun setLockdown(enabled: Boolean) { _lockdown.value = enabled }
}
