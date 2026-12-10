package app.murmur.core.vpn

import app.murmur.core.model.CaptureState
import app.murmur.core.model.Connection
import app.murmur.core.model.ConnectionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.TreeMap

/** Bytes and connection counts for one app during the current capture session. */
data class AppTraffic(
    val uid: Int,
    val packageName: String?,
    val appLabel: String?,
    val bytesSent: Long,
    val bytesRecv: Long,
    val connections: Int,
    val blocked: Int,
) {
    val totalBytes: Long get() = bytesSent + bytesRecv
}

/**
 * Thread-safe, throttled publisher of connection snapshots. Writers (the engine) call [publish] or
 * [publishAll] as often as they like; the UI-facing [connections] flow is rebuilt at most
 * [MAX_UPDATES_PER_SEC] times per second, newest first, capped at [CAPACITY].
 */
class LiveConnectionStore : ConnectionStore {

    private val _connections = MutableStateFlow<List<Connection>>(emptyList())
    private val _state = MutableStateFlow(CaptureState())
    private val _appTraffic = MutableStateFlow<List<AppTraffic>>(emptyList())

    override val connections: StateFlow<List<Connection>> = _connections.asStateFlow()
    override val state: StateFlow<CaptureState> = _state.asStateFlow()

    /** Per-app usage for the current session, biggest talker first. Extra API for stats/apps screens. */
    val appTraffic: StateFlow<List<AppTraffic>> = _appTraffic.asStateFlow()

    private val lock = Any()
    /** id -> connection, iterated newest (highest id) first. Guarded by [lock]. */
    private val table = TreeMap<Long, Connection>(Comparator.reverseOrder())
    /** Pending updates not yet folded into [table]. Guarded by [lock]. */
    private val pending = LinkedHashMap<Long, Connection>()
    /** Ids cleared by the user: later updates for these are dropped so cleared rows don't resurrect. */
    @Volatile private var clearedBelow = 0L

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val trigger = Channel<Unit>(Channel.CONFLATED)

    init {
        scope.launch {
            for (u in trigger) {
                flush()
                delay(1000L / MAX_UPDATES_PER_SEC)
            }
        }
    }

    override fun get(id: Long): Connection? = synchronized(lock) { pending[id] ?: table[id] }

    override fun clear() {
        synchronized(lock) {
            clearedBelow = maxOf(clearedBelow, (table.firstEntry()?.key ?: 0L) + 1, (pending.keys.maxOrNull() ?: 0L) + 1)
            table.clear()
            pending.clear()
        }
        _connections.value = emptyList()
    }

    /** Clears rows that may still be updated later (used when a new capture session starts). */
    fun reset() {
        synchronized(lock) {
            table.clear()
            pending.clear()
            clearedBelow = 0L
        }
        _connections.value = emptyList()
        _appTraffic.value = emptyList()
    }

    fun publish(c: Connection) {
        if (c.id < clearedBelow) return
        synchronized(lock) { pending[c.id] = c }
        trigger.trySend(Unit)
    }

    fun publishAll(list: Collection<Connection>) {
        if (list.isEmpty()) return
        synchronized(lock) { for (c in list) if (c.id >= clearedBelow) pending[c.id] = c }
        trigger.trySend(Unit)
    }

    fun setState(s: CaptureState) { _state.value = s }

    fun updateState(f: (CaptureState) -> CaptureState) { _state.update(f) }

    fun setAppTraffic(list: List<AppTraffic>) { _appTraffic.value = list }

    private fun flush() {
        val snapshot: List<Connection>
        synchronized(lock) {
            if (pending.isEmpty()) return
            for ((id, c) in pending) table[id] = c
            pending.clear()
            while (table.size > CAPACITY) table.pollLastEntry()
            snapshot = ArrayList(table.values)
        }
        _connections.value = snapshot
    }

    companion object {
        const val CAPACITY = 5000
        const val MAX_UPDATES_PER_SEC = 4
    }
}
