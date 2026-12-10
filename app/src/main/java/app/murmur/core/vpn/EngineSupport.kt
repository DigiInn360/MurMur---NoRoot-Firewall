package app.murmur.core.vpn

import app.murmur.core.model.BlockReason
import app.murmur.core.model.ConnStatus
import app.murmur.core.model.Connection
import app.murmur.core.model.Proto
import app.murmur.core.model.ThreatMatch
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.util.concurrent.atomic.AtomicLong

/** 5-tuple key. Addresses are compared by content. */
internal class FlowKey(val proto: Int, val src: ByteArray, val srcPort: Int, val dst: ByteArray, val dstPort: Int) {
    private val hash: Int = run {
        var h = proto
        h = 31 * h + src.contentHashCode()
        h = 31 * h + srcPort
        h = 31 * h + dst.contentHashCode()
        31 * h + dstPort
    }
    override fun hashCode() = hash
    override fun equals(other: Any?): Boolean =
        other is FlowKey && other.hash == hash && other.proto == proto && other.srcPort == srcPort &&
            other.dstPort == dstPort && other.src.contentEquals(src) && other.dst.contentEquals(dst)
}

/** Process-wide id source so rows from different capture sessions never collide. */
internal object ConnIds {
    private val next = AtomicLong(1)
    fun next(): Long = next.getAndIncrement()
}

/** Receives records whose state changed since the last publish. */
internal fun interface DirtySink { fun markDirty(r: ConnRecord) }

/**
 * Mutable per-flow bookkeeping owned by the engine thread. [snapshot] produces the immutable
 * [Connection] the UI sees.
 */
internal class ConnRecord(
    private val sink: DirtySink,
    val id: Long,
    val uid: Int,
    val packageName: String?,
    val appLabel: String?,
    val proto: Proto,
    val ipVersion: Int,
    val srcIp: String,
    val srcPort: Int,
    val dstIp: String,
    val dstPort: Int,
    val firstSeen: Long,
) {
    var domain: String? = null
        set(v) { if (v != field) { field = v; touch() } }
    var l7: String? = null
        set(v) { if (v != field) { field = v; touch() } }
    var lastSeen = firstSeen
    var bytesSent = 0L
    var bytesRecv = 0L
    var pktsSent = 0L
    var pktsRecv = 0L
    var status = ConnStatus.ACTIVE
        set(v) { if (v != field) { field = v; touch() } }
    var blockReason: BlockReason? = null
    var threat: ThreatMatch? = null
    private var payloadHead: ByteArray? = null
    var dirty = false

    fun touch() {
        if (!dirty) { dirty = true; sink.markDirty(this) }
    }

    fun addOut(bytes: Int, now: Long) {
        bytesSent += bytes; pktsSent++; lastSeen = now; touch()
    }

    fun addIn(bytes: Int, now: Long) {
        bytesRecv += bytes; pktsRecv++; lastSeen = now; touch()
    }

    val payloadHeadSize: Int get() = payloadHead?.size ?: 0

    /** Appends to the first [MAX_HEAD] outbound payload bytes. A fresh array each time: published snapshots stay immutable. */
    fun addPayload(b: ByteArray, off: Int, len: Int) {
        val have = payloadHead?.size ?: 0
        if (have >= MAX_HEAD || len <= 0) return
        val take = minOf(len, MAX_HEAD - have)
        val n = ByteArray(have + take)
        payloadHead?.let { System.arraycopy(it, 0, n, 0, have) }
        System.arraycopy(b, off, n, have, take)
        payloadHead = n
        touch()
    }

    fun block(reason: BlockReason, match: ThreatMatch?) {
        blockReason = reason
        if (match != null) threat = match
        status = ConnStatus.BLOCKED
        touch()
    }

    /** Ends the flow unless it already ended as blocked/error. */
    fun finish(error: Boolean = false) {
        if (status == ConnStatus.ACTIVE) status = if (error) ConnStatus.ERROR else ConnStatus.CLOSED
    }

    fun snapshot(): Connection = Connection(
        id = id, uid = uid, packageName = packageName, appLabel = appLabel, proto = proto, ipVersion = ipVersion,
        srcIp = srcIp, srcPort = srcPort, dstIp = dstIp, dstPort = dstPort, domain = domain, l7 = l7,
        countryCode = null, firstSeen = firstSeen, lastSeen = lastSeen, bytesSent = bytesSent, bytesRecv = bytesRecv,
        pktsSent = pktsSent, pktsRecv = pktsRecv, status = status, blockReason = blockReason, threat = threat,
        payloadHead = payloadHead,
    )

    companion object { const val MAX_HEAD = 512 }
}

/**
 * Bounded FIFO byte buffer that grows lazily (idle flows hold no memory) up to [maxCapacity].
 * Readable region is buf[start, end).
 */
internal class ByteQueue(private val maxCapacity: Int) {
    var buf: ByteArray = EMPTY
        private set
    var start = 0
        private set
    private var end = 0

    val size: Int get() = end - start
    val free: Int get() = maxCapacity - size

    /** Ensures at least min(want, free) contiguous writable bytes after [end]. Returns that count. */
    private fun makeRoom(want: Int): Int {
        val need = minOf(want, free)
        if (need <= 0) return 0
        if (buf.size - end >= need) return buf.size - end
        if (start > 0) {
            System.arraycopy(buf, start, buf, 0, size)
            end -= start; start = 0
            if (buf.size - end >= need) return buf.size - end
        }
        var cap = maxOf(buf.size * 2, INITIAL)
        while (cap - end < need) cap *= 2
        cap = minOf(cap, maxCapacity)
        buf = buf.copyOf(cap)
        return buf.size - end
    }

    fun write(src: ByteArray, off: Int, len: Int): Int {
        val n = minOf(len, free)
        if (n <= 0) return 0
        makeRoom(n)
        System.arraycopy(src, off, buf, end, n)
        end += n
        return n
    }

    /** Reads from [ch] into free space. Returns bytes read, 0 when full, -1 on EOF. */
    @Throws(IOException::class)
    fun readFrom(ch: SocketChannel): Int {
        val room = makeRoom(minOf(free, READ_CHUNK))
        if (room <= 0) return 0
        val n = ch.read(ByteBuffer.wrap(buf, end, minOf(room, free)))
        if (n > 0) end += n
        return n
    }

    @Throws(IOException::class)
    fun writeTo(ch: SocketChannel): Int {
        if (size == 0) return 0
        val n = ch.write(ByteBuffer.wrap(buf, start, size))
        if (n > 0) discard(n)
        return n
    }

    fun discard(n: Int) {
        start += minOf(n, size)
        if (start == end) {
            start = 0; end = 0
            if (buf.size > INITIAL * 4) buf = EMPTY // give memory back when idle
        }
    }

    companion object {
        private val EMPTY = ByteArray(0)
        private const val INITIAL = 8 * 1024
        private const val READ_CHUNK = 32 * 1024
    }
}

/** Small insertion-ordered LRU map. Not thread-safe. */
internal class Lru<K, V>(private val max: Int) : LinkedHashMap<K, V>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > max
}
