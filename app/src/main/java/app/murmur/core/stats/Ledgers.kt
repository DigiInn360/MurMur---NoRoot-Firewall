package app.murmur.core.stats

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val ledgerJson = Json { ignoreUnknownKeys = true }

private fun writeAtomically(f: File, text: String) {
    try {
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.writeText(text); tmp.delete() }
    } catch (_: Exception) { /* best effort; retried at the next interval */ }
}

/** One day of the weekly privacy report. Totals only: no destinations, no identifiers. */
@Serializable
data class DayTotals(
    /** Local date, "yyyy-MM-dd". */
    val day: String,
    val bytes: Long = 0,
    val connections: Int = 0,
    val blocked: Int = 0,
    val threats: Int = 0,
    val trackerConnections: Int = 0,
) {
    val allowed: Int get() = (connections - blocked - threats).coerceAtLeast(0)
}

/**
 * Per-day totals for the last [KEEP_DAYS] days, stored in filesDir/stats/days.json so the
 * weekly report survives restarts. Written at most once a minute.
 */
class DayLedger(context: Context) {
    private val file = File(context.filesDir, "stats/days.json")
    private val map = LinkedHashMap<String, DayTotals>()
    private var dirty = false
    private var lastSave = 0L
    private val _days = MutableStateFlow<List<DayTotals>>(emptyList())
    /** Oldest first, only days with data. */
    val days: StateFlow<List<DayTotals>> = _days

    init {
        try {
            if (file.exists()) ledgerJson.decodeFromString(ListSerializer(DayTotals.serializer()), file.readText())
                .forEach { map[it.day] = it }
        } catch (_: Exception) {}
        publish()
    }

    private fun key(ms: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))

    private inline fun edit(ms: Long, f: (DayTotals) -> DayTotals) {
        val k = key(ms)
        map[k] = f(map[k] ?: DayTotals(k))
        dirty = true
    }

    fun addConnection(ms: Long, category: Int, tracker: Boolean) = edit(ms) {
        it.copy(
            connections = it.connections + 1,
            blocked = it.blocked + if (category == TrafficStats.CAT_BLOCKED) 1 else 0,
            threats = it.threats + if (category == TrafficStats.CAT_THREAT) 1 else 0,
            trackerConnections = it.trackerConnections + if (tracker) 1 else 0,
        )
    }

    fun reclassifyBlocked(ms: Long) = edit(ms) { it.copy(blocked = it.blocked + 1) }

    fun addBytes(ms: Long, bytes: Long) = edit(ms) { it.copy(bytes = it.bytes + bytes) }

    fun persistIfDue(now: Long) {
        if (!dirty) return
        publish()
        if (now - lastSave < 60_000) return
        lastSave = now
        dirty = false
        writeAtomically(file, ledgerJson.encodeToString(ListSerializer(DayTotals.serializer()), map.values.toList()))
    }

    private fun publish() {
        val cutoff = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -(KEEP_DAYS - 1)) }.timeInMillis
        val keep = key(cutoff)
        map.keys.removeAll { it < keep }
        _days.value = map.values.sortedBy { it.day }
    }

    companion object { const val KEEP_DAYS = 14 }
}

/** An app reached a country Murmur had never seen it reach before. */
data class NewCountryEvent(
    val packageName: String,
    val appLabel: String,
    val uid: Int,
    val countryCode: String,
    val connectionId: Long,
    val at: Long,
)

/**
 * Remembers which countries each app has contacted, across sessions (filesDir/stats/countries.json).
 * A "new country" event fires only for apps with history from an earlier session, so the first
 * run doesn't flag everything as new.
 */
class CountryLedger(context: Context) {
    private val file = File(context.filesDir, "stats/countries.json")
    private val byApp = HashMap<String, MutableSet<String>>()
    private val historic: Set<String>
    private var dirty = false
    private var lastSave = 0L
    private val _events = MutableStateFlow<List<NewCountryEvent>>(emptyList())
    /** Newest first. */
    val events: StateFlow<List<NewCountryEvent>> = _events

    init {
        try {
            if (file.exists()) {
                ledgerJson.decodeFromString(MapSerializer(String.serializer(), ListSerializer(String.serializer())), file.readText())
                    .forEach { (k, v) -> byApp[k] = v.toMutableSet() }
            }
        } catch (_: Exception) {}
        historic = byApp.keys.toSet()
    }

    fun observe(pkg: String, label: String, uid: Int, cc: String, connectionId: Long, at: Long) {
        val set = byApp.getOrPut(pkg) { mutableSetOf() }
        if (set.add(cc)) {
            dirty = true
            if (pkg in historic) {
                _events.value = (listOf(NewCountryEvent(pkg, label, uid, cc, connectionId, at)) + _events.value).take(50)
            }
        }
    }

    fun dismissAll() { _events.value = emptyList() }

    fun persistIfDue(now: Long) {
        if (!dirty || now - lastSave < 60_000) return
        lastSave = now
        dirty = false
        writeAtomically(file, ledgerJson.encodeToString(
            MapSerializer(String.serializer(), ListSerializer(String.serializer())),
            byApp.mapValues { it.value.sorted() },
        ))
    }
}
