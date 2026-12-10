package app.murmur.core.stats

import android.content.Context
import app.murmur.core.model.ConnStatus
import app.murmur.core.model.Connection
import app.murmur.core.model.ConnectionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Counts that every breakdown shares. */
data class Tally(
    val bytes: Long = 0,
    val connections: Int = 0,
    val blocked: Int = 0,
    val threats: Int = 0,
)

data class AppStat(
    val uid: Int,
    val label: String,
    val packageName: String?,
    val tally: Tally,
    val countries: Int,
    val destinations: Int,
    val trackerCompanies: Int,
)

/** A ranked row keyed by destination, country code or protocol name. */
data class KeyStat(val key: String, val tally: Tally, val apps: Int)

data class TrackerStat(
    val company: String,
    val tally: Tally,
    val appLabels: List<String>,
    val domains: List<String>,
)

/** One minute of the last hour. Connections are counted in the minute they started. */
data class MinuteBucket(
    val minuteStart: Long,
    val bytesSent: Long = 0,
    val bytesRecv: Long = 0,
    val allowed: Int = 0,
    val blocked: Int = 0,
    val threats: Int = 0,
) {
    val bytes: Long get() = bytesSent + bytesRecv
}

data class StatsSnapshot(
    val sessionStart: Long? = null,
    val total: Tally = Tally(),
    val bytesSent: Long = 0,
    val bytesRecv: Long = 0,
    /** Connections by outcome; each counted once: threat match, else cancelled, else allowed. */
    val allowedCount: Int = 0,
    val cancelledCount: Int = 0,
    val threatCount: Int = 0,
    val apps: List<AppStat> = emptyList(),
    val destinations: List<KeyStat> = emptyList(),
    val countries: List<KeyStat> = emptyList(),
    val protocols: List<KeyStat> = emptyList(),
    val trackers: List<TrackerStat> = emptyList(),
    /** Exactly 60 buckets, oldest first, the last one is the current minute. */
    val minutes: List<MinuteBucket> = emptyList(),
    /** Every connection that matched a threat list this session, newest first (kept even after it leaves the board). */
    val threatConnections: List<Connection> = emptyList(),
)

/**
 * Session statistics built incrementally from the engine's capped connection list.
 *
 * Each connection is remembered by id with the byte counts already credited, so only deltas
 * are added: stats stay correct after a connection scrolls off the capped board, and nothing
 * is counted twice. Runs once a second on a background dispatcher; all data stays on device.
 */
class TrafficStats(
    context: Context,
    private val source: ConnectionStore,
    scope: CoroutineScope,
) {
    val days = DayLedger(context)
    val countryLedger = CountryLedger(context)

    private val _snapshot = MutableStateFlow(StatsSnapshot(minutes = emptyMinutes(System.currentTimeMillis())))
    val snapshot: StateFlow<StatsSnapshot> = _snapshot

    private class Seen(var bytesSent: Long, var bytesRecv: Long, var blocked: Boolean, var threat: Boolean, val category: Int, val firstMinute: Long)

    private class MTally {
        var bytes = 0L; var conns = 0; var blocked = 0; var threats = 0
        fun freeze() = Tally(bytes, conns, blocked, threats)
    }

    private class MApp(val uid: Int) {
        var label = ""; var pkg: String? = null
        val t = MTally()
        val countries = HashSet<String>()
        val destinations = HashSet<String>()
        val trackers = HashSet<String>()
    }

    private class MKey { val t = MTally(); val apps = HashSet<Int>() }
    private class MTracker { val t = MTally(); val apps = HashSet<String>(); val domains = HashSet<String>() }
    private class MBucket(val start: Long) { var sent = 0L; var recv = 0L; var allowed = 0; var blocked = 0; var threats = 0 }

    private val seen = HashMap<Long, Seen>()
    private val categories = IntArray(3)
    private val total = MTally()
    private var sent = 0L
    private var recv = 0L
    private var sessionStart: Long? = null
    private val apps = HashMap<Int, MApp>()
    private val destinations = HashMap<String, MKey>()
    private val countries = HashMap<String, MKey>()
    private val protocols = HashMap<String, MKey>()
    private val trackers = HashMap<String, MTracker>()
    private val buckets = HashMap<Long, MBucket>()
    private val threatConns = LinkedHashMap<Long, Connection>()
    private var lastList: List<Connection>? = null
    private var lastMinute = 0L

    init {
        scope.launch(Dispatchers.Default) {
            while (true) {
                tick()
                delay(1_000)
            }
        }
    }

    private fun tick() {
        val list = source.connections.value
        val now = System.currentTimeMillis()
        val minute = now / MINUTE * MINUTE
        if (list === lastList && minute == lastMinute) return
        lastList = list
        lastMinute = minute
        if (list.isEmpty() && seen.isNotEmpty()) reset() // the user cleared the board
        for (c in list) ingest(c)
        if (seen.size > list.size) {
            val live = HashSet<Long>(list.size * 2)
            list.forEach { live += it.id }
            seen.keys.retainAll(live)
        }
        buckets.keys.removeAll { it < minute - 59 * MINUTE }
        days.persistIfDue(now)
        countryLedger.persistIfDue(now)
        publish(minute)
    }

    private fun reset() {
        seen.clear(); apps.clear(); destinations.clear(); countries.clear(); protocols.clear()
        trackers.clear(); buckets.clear(); threatConns.clear()
        total.bytes = 0; total.conns = 0; total.blocked = 0; total.threats = 0
        sent = 0; recv = 0; sessionStart = null
        categories.fill(0)
    }

    private fun category(c: Connection) = when {
        c.threat != null -> CAT_THREAT
        c.status == ConnStatus.BLOCKED -> CAT_BLOCKED
        else -> CAT_ALLOWED
    }

    private fun ingest(c: Connection) {
        val prev = seen[c.id]
        val dest = c.domain ?: c.dstIp
        val proto = c.l7 ?: c.proto.name
        val company = TrackerCatalog.companyFor(c.domain)
        val app = apps.getOrPut(c.uid) { MApp(c.uid) }
        app.label = c.appLabel ?: c.packageName ?: app.label.ifEmpty { "Unknown app (${c.uid})" }
        if (app.pkg == null) app.pkg = c.packageName
        val dKey = destinations.getOrPut(dest) { MKey() }
        val cKey = c.countryCode?.uppercase()?.let { countries.getOrPut(it) { MKey() } }
        val pKey = protocols.getOrPut(proto) { MKey() }
        val tKey = company?.let { trackers.getOrPut(it) { MTracker() } }
        val isBlocked = c.status == ConnStatus.BLOCKED
        val isThreat = c.threat != null

        val s: Seen
        if (prev == null) {
            val firstMinute = c.firstSeen / MINUTE * MINUTE
            s = Seen(0, 0, false, false, category(c), firstMinute)
            seen[c.id] = s
            if (sessionStart == null || c.firstSeen < sessionStart!!) sessionStart = c.firstSeen
            forEachTally(app.t, dKey.t, cKey?.t, pKey.t, tKey?.t) { it.conns++ }
            total.conns++
            app.destinations += dest
            c.countryCode?.let { app.countries += it.uppercase() }
            company?.let { app.trackers += it; tKey!!.apps += app.label; tKey.domains += c.domain!! }
            dKey.apps += c.uid; cKey?.apps?.add(c.uid); pKey.apps += c.uid
            categories[s.category]++
            bucket(firstMinute)?.let {
                when (s.category) { CAT_THREAT -> it.threats++; CAT_BLOCKED -> it.blocked++; else -> it.allowed++ }
            }
            days.addConnection(c.firstSeen, s.category, company != null)
            c.packageName?.let { pkg -> c.countryCode?.let { cc -> countryLedger.observe(pkg, app.label, c.uid, cc.uppercase(), c.id, c.firstSeen) } }
        } else s = prev

        if (isBlocked && !s.blocked) {
            s.blocked = true
            total.blocked++
            forEachTally(app.t, dKey.t, cKey?.t, pKey.t, tKey?.t) { it.blocked++ }
            if (prev != null && s.category == CAT_ALLOWED) {
                bucket(s.firstMinute)?.let { it.allowed--; it.blocked++ }
                days.reclassifyBlocked(c.firstSeen)
                categories[CAT_ALLOWED]--; categories[CAT_BLOCKED]++
            }
        }
        if (isThreat && !s.threat) {
            s.threat = true
            total.threats++
            forEachTally(app.t, dKey.t, cKey?.t, pKey.t, tKey?.t) { it.threats++ }
        }
        if (isThreat) {
            threatConns.remove(c.id)
            threatConns[c.id] = c
            if (threatConns.size > MAX_THREAT_ROWS) threatConns.remove(threatConns.keys.first())
        }

        val dSent = (c.bytesSent - s.bytesSent).coerceAtLeast(0)
        val dRecv = (c.bytesRecv - s.bytesRecv).coerceAtLeast(0)
        if (dSent + dRecv > 0) {
            s.bytesSent = c.bytesSent; s.bytesRecv = c.bytesRecv
            sent += dSent; recv += dRecv
            total.bytes += dSent + dRecv
            forEachTally(app.t, dKey.t, cKey?.t, pKey.t, tKey?.t) { it.bytes += dSent + dRecv }
            bucket(c.lastSeen / MINUTE * MINUTE)?.let { it.sent += dSent; it.recv += dRecv }
            days.addBytes(c.lastSeen, dSent + dRecv)
        }
    }

    private inline fun forEachTally(a: MTally, b: MTally, c: MTally?, d: MTally, e: MTally?, f: (MTally) -> Unit) {
        f(a); f(b); c?.let(f); f(d); e?.let(f)
    }

    private fun bucket(minute: Long): MBucket? {
        val now = System.currentTimeMillis() / MINUTE * MINUTE
        if (minute < now - 59 * MINUTE || minute > now + MINUTE) return null
        return buckets.getOrPut(minute) { MBucket(minute) }
    }

    private fun publish(minute: Long) {
        fun ranked(m: Map<String, MKey>) = m.entries
            .map { KeyStat(it.key, it.value.t.freeze(), it.value.apps.size) }
            .sortedWith(compareByDescending<KeyStat> { it.tally.bytes }.thenByDescending { it.tally.connections })
            .take(MAX_ROWS)
        _snapshot.value = StatsSnapshot(
            sessionStart = sessionStart,
            total = total.freeze(),
            bytesSent = sent,
            bytesRecv = recv,
            allowedCount = categories[CAT_ALLOWED],
            cancelledCount = categories[CAT_BLOCKED],
            threatCount = categories[CAT_THREAT],
            apps = apps.values
                .map { AppStat(it.uid, it.label, it.pkg, it.t.freeze(), it.countries.size, it.destinations.size, it.trackers.size) }
                .sortedWith(compareByDescending<AppStat> { it.tally.bytes }.thenByDescending { it.tally.connections })
                .take(MAX_ROWS),
            destinations = ranked(destinations),
            countries = ranked(countries),
            protocols = protocols.entries
                .map { KeyStat(it.key, it.value.t.freeze(), it.value.apps.size) }
                .sortedByDescending { it.tally.connections },
            trackers = trackers.entries
                .map { TrackerStat(it.key, it.value.t.freeze(), it.value.apps.sorted(), it.value.domains.sorted()) }
                .sortedByDescending { it.tally.connections },
            minutes = (59 downTo 0).map { back ->
                val start = minute - back * MINUTE
                buckets[start]?.let { MinuteBucket(start, it.sent, it.recv, it.allowed.coerceAtLeast(0), it.blocked, it.threats) }
                    ?: MinuteBucket(start)
            },
            threatConnections = threatConns.values.reversed(),
        )
    }

    private fun emptyMinutes(now: Long): List<MinuteBucket> {
        val minute = now / MINUTE * MINUTE
        return (59 downTo 0).map { MinuteBucket(minute - it * MINUTE) }
    }

    companion object {
        const val MINUTE = 60_000L
        const val CAT_ALLOWED = 0
        const val CAT_BLOCKED = 1
        const val CAT_THREAT = 2
        private const val MAX_ROWS = 50
        private const val MAX_THREAT_ROWS = 200
    }
}
