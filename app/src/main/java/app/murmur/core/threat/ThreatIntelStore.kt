package app.murmur.core.threat

import android.content.Context
import app.murmur.core.model.IndicatorKind
import app.murmur.core.model.ThreatIntel
import app.murmur.core.model.ThreatMatch
import app.murmur.core.stats.StatsHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

/** Everything the Shield screen shows about one list. */
data class ThreatListStatus(
    val def: ThreatListDef,
    val enabled: Boolean,
    val ruleCount: Int,
    /** Epoch ms of the last successful download; null for never (or built-in). */
    val lastUpdated: Long?,
    val updating: Boolean,
    /** Plain-language reason the last update failed, if it did. */
    val error: String?,
) {
    val builtIn: Boolean get() = def.url == null
}

@Serializable
private data class ListMeta(
    val enabled: Boolean? = null,
    val lastUpdated: Long = 0,
    val ruleCount: Int = 0,
    val error: String? = null,
    val lastModified: String? = null,
    val etag: String? = null,
)

@Serializable
private data class StoreMeta(
    val lists: Map<String, ListMeta> = emptyMap(),
    val autoUpdate: Boolean = true,
)

/**
 * Threat intelligence from public blocklists.
 *
 * Network: the ONLY thing Murmur fetches from the internet. Lists are downloaded over HTTPS
 * directly from each publisher, on request ("Update now") and on a coroutine schedule while
 * the app process is alive (on start, then hourly checks; a list refreshes when older than
 * [REFRESH_AFTER_MS]). WorkManager is not a dependency, so no refresh happens while the
 * process is dead; the next start catches up.
 *
 * Packet path: [matchDomain]/[matchIp] read one volatile immutable snapshot; no locks.
 */
class ThreatIntelStore(context: Context, private val scope: CoroutineScope) : ThreatIntel {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "threat").apply { mkdirs() }
    private val metaFile = File(dir, "meta.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    private class Loaded(val def: ThreatListDef, val index: ThreatIndex)

    @Volatile private var snapshot: List<Loaded> = emptyList()
    private val indexes = HashMap<String, ThreatIndex>()
    private var meta = StoreMeta()

    private val _lists = MutableStateFlow(ThreatLists.all.map { initialStatus(it) })
    val lists: StateFlow<List<ThreatListStatus>> = _lists

    private val _updating = MutableStateFlow(false)
    val updating: StateFlow<Boolean> = _updating

    private val _autoUpdate = MutableStateFlow(true)
    val autoUpdate: StateFlow<Boolean> = _autoUpdate

    /** Total rules currently armed across enabled lists. */
    private val _activeRules = MutableStateFlow(0)
    val activeRules: StateFlow<Int> = _activeRules

    init {
        // Built-in list is armed synchronously so detection works from the first packet.
        val builtIn = ThreatLists.byId(ThreatLists.BUILT_IN_ID)!!
        indexes[builtIn.id] = ThreatIndex.ofDomains(ThreatLists.builtInDomains)
        snapshot = listOf(Loaded(builtIn, indexes[builtIn.id]!!))
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                meta = readMeta()
                _autoUpdate.value = meta.autoUpdate
                for (def in ThreatLists.all) if (isEnabled(def) && def.url != null) loadFromDisk(def)
                rebuild()
            }
            var first = true
            while (true) {
                if (_autoUpdate.value) refreshStale(force = false, initial = first)
                first = false
                delay(CHECK_EVERY_MS)
            }
        }
        // Stats aggregation needs the container, which is assigned right after this constructor.
        StatsHub.startWhenReady(scope)
    }

    // ---- ThreatIntel (packet path) ----

    override fun matchDomain(domain: String): ThreatMatch? {
        val loaded = snapshot
        if (loaded.isEmpty() || domain.isEmpty()) return null
        val d = domain.trimEnd('.').lowercase()
        var i = 0
        while (i < d.length) {
            val dot = d.indexOf('.', i)
            if (dot < 0) break // never match a bare TLD
            val h = DomainHash.of(d, i, d.length)
            for (l in loaded) {
                if (l.index.hasDomainHash(h)) return ThreatMatch(l.def.name, d.substring(i), IndicatorKind.DOMAIN)
            }
            i = dot + 1
        }
        return null
    }

    override fun matchIp(ip: String): ThreatMatch? {
        val loaded = snapshot
        if (loaded.isEmpty() || ip.isEmpty()) return null
        val v4 = IpCodec.parseV4(ip)
        if (v4 != null) {
            for (l in loaded) {
                val rule = l.index.matchV4(v4) ?: continue
                return ThreatMatch(l.def.name, rule, IndicatorKind.IP)
            }
            return null
        }
        val v6 = IpCodec.normaliseV6(ip) ?: return null
        for (l in loaded) if (l.index.hasV6(v6)) return ThreatMatch(l.def.name, v6, IndicatorKind.IP)
        return null
    }

    // ---- UI API ----

    /** Downloads every enabled list now, regardless of age. */
    fun updateNow() {
        scope.launch(Dispatchers.IO) { refreshStale(force = true, initial = false) }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val def = ThreatLists.byId(id) ?: return
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                editMeta(id) { it.copy(enabled = enabled) }
                if (enabled) {
                    if (def.url == null) indexes[id] = ThreatIndex.ofDomains(ThreatLists.builtInDomains)
                    else loadFromDisk(def)
                } else {
                    indexes.remove(id) // free the memory of disabled lists
                }
                rebuild()
            }
            // Turning on a list that was never downloaded fetches it straight away.
            if (enabled && def.url != null && !File(dir, "$id.txt").exists()) {
                refreshStale(force = true, initial = false, only = id)
            }
        }
    }

    fun setAutoUpdate(enabled: Boolean) {
        _autoUpdate.value = enabled
        scope.launch(Dispatchers.IO) {
            mutex.withLock { meta = meta.copy(autoUpdate = enabled); writeMeta() }
        }
    }

    // ---- internals ----

    private fun isEnabled(def: ThreatListDef) = meta.lists[def.id]?.enabled ?: def.defaultEnabled

    private fun initialStatus(def: ThreatListDef) = ThreatListStatus(
        def = def,
        enabled = def.defaultEnabled,
        ruleCount = if (def.url == null) ThreatLists.builtInDomains.size else 0,
        lastUpdated = null,
        updating = false,
        error = null,
    )

    private suspend fun refreshStale(force: Boolean, initial: Boolean, only: String? = null) {
        val now = System.currentTimeMillis()
        val due = mutex.withLock {
            ThreatLists.all.filter { def ->
                def.url != null && isEnabled(def) && (only == null || def.id == only) &&
                    (force || now - (meta.lists[def.id]?.lastUpdated ?: 0L) > REFRESH_AFTER_MS)
            }
        }
        if (due.isEmpty()) return
        if (initial) delay(STARTUP_GRACE_MS) // let the UI settle before touching the network
        _updating.value = true
        try {
            for (def in due) {
                setUpdating(def.id, true)
                val result = download(def)
                mutex.withLock {
                    when (result) {
                        is Fetch.Fresh -> {
                            indexes[def.id] = result.index
                            editMeta(def.id) {
                                it.copy(lastUpdated = System.currentTimeMillis(), ruleCount = result.index.ruleCount, error = null, lastModified = result.lastModified, etag = result.etag)
                            }
                        }
                        Fetch.NotModified -> {
                            if (indexes[def.id] == null) loadFromDisk(def)
                            editMeta(def.id) { it.copy(lastUpdated = System.currentTimeMillis(), error = null) }
                        }
                        is Fetch.Failed -> editMeta(def.id) { it.copy(error = result.reason) }
                    }
                    rebuild()
                }
                setUpdating(def.id, false)
            }
        } finally {
            _updating.value = false
        }
    }

    private sealed interface Fetch {
        class Fresh(val index: ThreatIndex, val lastModified: String?, val etag: String?) : Fetch
        data object NotModified : Fetch
        class Failed(val reason: String) : Fetch
    }

    private fun download(def: ThreatListDef): Fetch {
        val url = def.url ?: return Fetch.Failed("No source")
        val target = File(dir, "${def.id}.txt")
        val tmp = File(dir, "${def.id}.part")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as? HttpsURLConnection) ?: return Fetch.Failed("Refused: source is not HTTPS")
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Murmur-blocklist-updater")
            conn.setRequestProperty("Accept", "text/plain, */*")
            val m = meta.lists[def.id]
            if (target.exists()) {
                m?.etag?.let { conn.setRequestProperty("If-None-Match", it) }
                m?.lastModified?.let { conn.setRequestProperty("If-Modified-Since", it) }
            }
            when (val code = conn.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> Fetch.NotModified
                in 200..299 -> {
                    conn.inputStream.use { copyCapped(it, tmp) }
                    val index = tmp.bufferedReader().use { ThreatIndex.parse(it) }
                    if (index.ruleCount == 0) {
                        tmp.delete()
                        Fetch.Failed("The download had no usable entries")
                    } else {
                        if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
                        Fetch.Fresh(index, conn.getHeaderField("Last-Modified"), conn.getHeaderField("ETag"))
                    }
                }
                else -> Fetch.Failed("The server answered $code")
            }
        } catch (_: UnknownHostException) {
            Fetch.Failed("No internet connection, or the server could not be found")
        } catch (_: SocketTimeoutException) {
            Fetch.Failed("The server took too long to answer")
        } catch (_: SSLException) {
            Fetch.Failed("Secure connection failed")
        } catch (_: TooLarge) {
            tmp.delete()
            Fetch.Failed("The list was larger than ${MAX_DOWNLOAD_BYTES shr 20} MB and was skipped")
        } catch (_: IOException) {
            Fetch.Failed("Download failed")
        } catch (_: SecurityException) {
            Fetch.Failed("Download not permitted")
        } finally {
            conn?.disconnect()
        }
    }

    private class TooLarge : IOException()

    private fun copyCapped(input: InputStream, out: File) {
        out.outputStream().buffered().use { o ->
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > MAX_DOWNLOAD_BYTES) throw TooLarge()
                o.write(buf, 0, n)
            }
        }
    }

    private fun loadFromDisk(def: ThreatListDef) {
        val f = File(dir, "${def.id}.txt")
        if (!f.exists()) return
        try {
            indexes[def.id] = f.bufferedReader().use { ThreatIndex.parse(it) }
        } catch (_: IOException) {
            editMeta(def.id) { it.copy(error = "Stored copy could not be read; update to fix") }
        }
    }

    /** Must hold [mutex]. Publishes a new packet-path snapshot and UI status. */
    private fun rebuild() {
        val loaded = ThreatLists.all.mapNotNull { def ->
            if (!isEnabled(def)) return@mapNotNull null
            indexes[def.id]?.let { Loaded(def, it) }
        }
        snapshot = loaded
        _activeRules.value = loaded.sumOf { it.index.ruleCount }
        val updatingIds = _lists.value.filter { it.updating }.map { it.def.id }.toSet()
        _lists.value = ThreatLists.all.map { def ->
            val m = meta.lists[def.id]
            ThreatListStatus(
                def = def,
                enabled = isEnabled(def),
                ruleCount = indexes[def.id]?.ruleCount ?: m?.ruleCount ?: 0,
                lastUpdated = m?.lastUpdated?.takeIf { it > 0 },
                updating = def.id in updatingIds,
                error = m?.error,
            )
        }
    }

    private fun setUpdating(id: String, on: Boolean) {
        _lists.update { list -> list.map { if (it.def.id == id) it.copy(updating = on) else it } }
    }

    private fun editMeta(id: String, f: (ListMeta) -> ListMeta) {
        meta = meta.copy(lists = meta.lists + (id to f(meta.lists[id] ?: ListMeta())))
        writeMeta()
    }

    private fun readMeta(): StoreMeta = try {
        if (metaFile.exists()) json.decodeFromString(StoreMeta.serializer(), metaFile.readText()) else StoreMeta()
    } catch (_: Exception) { StoreMeta() }

    private fun writeMeta() {
        try {
            val tmp = File(dir, "meta.json.tmp")
            tmp.writeText(json.encodeToString(StoreMeta.serializer(), meta))
            if (!tmp.renameTo(metaFile)) { metaFile.writeText(tmp.readText()); tmp.delete() }
        } catch (_: IOException) { /* status stays in memory; retried on next change */ }
    }

    companion object {
        const val REFRESH_AFTER_MS = 24L * 60 * 60 * 1000
        private const val CHECK_EVERY_MS = 60L * 60 * 1000
        private const val STARTUP_GRACE_MS = 5_000L
        private const val MAX_DOWNLOAD_BYTES = 40L shl 20
    }
}
