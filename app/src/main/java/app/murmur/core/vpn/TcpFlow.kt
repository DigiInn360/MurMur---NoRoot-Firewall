package app.murmur.core.vpn

import android.util.Log
import app.murmur.core.model.BlockReason
import app.murmur.core.model.ThreatMatch
import app.murmur.core.net.IpPacket
import app.murmur.core.net.Packets
import app.murmur.core.net.TCP_ACK
import app.murmur.core.net.TCP_FIN
import app.murmur.core.net.TCP_PSH
import app.murmur.core.net.TCP_RST
import app.murmur.core.net.TCP_SYN
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.channels.SelectionKey
import java.nio.channels.SocketChannel
import kotlin.random.Random

/**
 * One TCP connection, terminated locally toward the app and bridged to a protected
 * [SocketChannel] toward the destination. Engine-thread only.
 *
 * Simplifications that are safe on a lossless local TUN link: no window scaling (we never echo
 * the option, so both sides use unscaled windows), no SACK, go-back-N retransmission with
 * exponential RTO, out-of-order segments from the app are dropped and re-requested via dup ACK.
 */
internal class TcpFlow(
    private val eng: CaptureEngine,
    val key: FlowKey,
    val rec: ConnRecord,
    private val ver: Int,
    private val appAddr: ByteArray,
    private val appPort: Int,
    private val remAddr: ByteArray,
    private val remPort: Int,
    appIsn: Int,
    appMss: Int,
    appWindow: Int,
    now: Long,
) {
    enum class State { CONNECTING, SYN_RCVD, ESTABLISHED, CLOSED }

    var state = State.CONNECTING
        private set
    private var channel: SocketChannel? = null
    private var selKey: SelectionKey? = null

    private val isn = Random.nextInt()
    private var rcvNxt = appIsn + 1
    private var sndUna = isn
    private var sndNxt = isn
    private var appWnd = appWindow
    private val ourMss = eng.mtu - (if (ver == 4) 20 else 40) - 20
    private val sendMss = minOf(if (appMss > 0) appMss else 536, ourMss)

    private val toRemote = ByteQueue(TO_REMOTE_MAX)
    private val toApp = ByteQueue(TO_APP_MAX)

    private var appFin = false
    private var remoteEof = false
    private var outShut = false
    private var finSent = false
    private var finAcked = false
    private var finSeq = 0
    private var lastAdvertised = 0

    private val createdAt = now
    var lastActivity = now
        private set
    private var rto = RTO_MIN
    private var rtoAt = 0L
    private var retries = 0

    /** Sniffing state for SNI / Host detection on the opening bytes. */
    var sniffBuf: ByteArray? = ByteArray(0)
    var sniffDone = false

    // ---- setup ---------------------------------------------------------------------------

    fun open(target: InetSocketAddress) {
        val ch = SocketChannel.open()
        channel = ch
        try {
            ch.configureBlocking(false)
            if (!eng.protect(ch.socket())) throw IOException("protect() refused")
            ch.socket().tcpNoDelay = true
            ch.socket().keepAlive = true
            val done = ch.connect(target)
            selKey = ch.register(eng.selector, if (done) 0 else SelectionKey.OP_CONNECT, this)
            if (done) onConnected()
        } catch (e: Exception) {
            Log.d(TAG, "connect ${rec.dstIp}:${rec.dstPort} failed: ${e.message}")
            connectFailed()
        }
    }

    fun onConnectable() {
        val ch = channel ?: return
        try {
            if (!ch.finishConnect()) return
        } catch (e: IOException) {
            connectFailed(); return
        }
        onConnected()
    }

    private fun onConnected() {
        state = State.SYN_RCVD
        sndNxt = isn + 1
        sendSynAck()
        rtoAt = eng.now + rto
        updateInterest()
    }

    private fun connectFailed() {
        // Tell the app the way a real host would: RST to its SYN.
        eng.writeTun(Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, 0, rcvNxt, TCP_RST or TCP_ACK, 0), null)
        close(error = true)
    }

    // ---- packets from the app --------------------------------------------------------------

    fun onAppPacket(p: IpPacket) {
        lastActivity = eng.now
        if (p.has(TCP_RST)) { close(); return }
        when (state) {
            State.CONNECTING -> return // SYN retransmits while we connect upstream
            State.CLOSED -> return
            State.SYN_RCVD -> {
                if (p.has(TCP_SYN)) {
                    if (p.tcpSeq + 1 == rcvNxt) sendSynAck()
                    return
                }
                if (!p.has(TCP_ACK)) return
                if (p.tcpAck != isn + 1) {
                    eng.writeTun(Packets.buildRstFor(p), null)
                    close(); return
                }
                state = State.ESTABLISHED
                sndUna = isn + 1
                appWnd = p.tcpWindow
                rtoAt = 0; retries = 0; rto = RTO_MIN
                updateInterest()
            }
            State.ESTABLISHED -> {
                if (p.has(TCP_SYN)) { sendAck(); return } // stale SYN or port reuse: challenge ACK
            }
        }
        if (p.has(TCP_ACK)) onAck(p.tcpAck, p.tcpWindow)
        if (p.payloadLength > 0 || p.has(TCP_FIN)) onData(p)
        if (state == State.CLOSED) return
        trySendToApp()
        maybeFinish()
    }

    private fun onAck(ack: Int, window: Int) {
        val acked = ack - sndUna
        val inFlight = sndNxt - sndUna
        val maxAck = inFlight + (if (finSent) 1 else 0)
        if (acked < 0 || acked > maxAck) return // old or bogus
        appWnd = window
        if (acked == 0) return
        val dataAcked = minOf(acked, inFlight)
        toApp.discard(dataAcked)
        sndUna += dataAcked
        if (finSent && ack == finSeq + 1) finAcked = true
        retries = 0; rto = RTO_MIN
        rtoAt = if (sndNxt != sndUna || (finSent && !finAcked)) eng.now + rto else 0
        updateInterest()
    }

    private fun onData(p: IpPacket) {
        if (appFin) { sendAck(); return }
        val len = p.payloadLength
        val skip = rcvNxt - p.tcpSeq
        if (skip < 0) { sendAck(); return } // gap: ask again for what we expect
        val fin = p.has(TCP_FIN)
        if (skip > len || (skip == len && !fin)) { sendAck(); return } // pure retransmit / keepalive
        val take = len - skip
        var accepted = 0
        if (take > 0) {
            accepted = toRemote.write(p.buf, p.payloadOffset + skip, take)
            if (accepted > 0) {
                rcvNxt += accepted
                eng.onOutboundPayload(this, p.buf, p.payloadOffset + skip, accepted)
                if (state == State.CLOSED) return
            }
        }
        if (fin && accepted == take) {
            rcvNxt += 1
            appFin = true
            if (toRemote.size == 0) shutdownOutput()
        }
        sendAck()
        updateInterest()
    }

    // ---- socket events ---------------------------------------------------------------------

    fun onReadable() {
        val ch = channel ?: return
        try {
            val n = toApp.readFrom(ch)
            if (n < 0) remoteEof = true
        } catch (e: IOException) {
            abort(); return
        }
        lastActivity = eng.now
        trySendToApp()
        updateInterest()
        maybeFinish()
    }

    fun onWritable() {
        val ch = channel ?: return
        try {
            toRemote.writeTo(ch)
        } catch (e: IOException) {
            abort(); return
        }
        lastActivity = eng.now
        if (toRemote.size == 0 && appFin) shutdownOutput()
        // Window update when the app may be stalled on a small window.
        val wnd = window()
        if (state == State.ESTABLISHED && lastAdvertised < sendMss && wnd >= sendMss) sendAck()
        updateInterest()
        maybeFinish()
    }

    private fun shutdownOutput() {
        if (outShut) return
        outShut = true
        try { channel?.shutdownOutput() } catch (_: IOException) {}
    }

    // ---- toward the app --------------------------------------------------------------------

    private fun window(): Int = minOf(toRemote.free, 0xFFFF)

    private fun curSeq(): Int = if (finSent) finSeq + 1 else sndNxt

    private fun sendAck() {
        val w = window()
        lastAdvertised = w
        eng.writeTun(Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, curSeq(), rcvNxt, TCP_ACK, w), rec)
    }

    private fun sendSynAck() {
        val w = window()
        lastAdvertised = w
        eng.writeTun(Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, isn, rcvNxt, TCP_SYN or TCP_ACK, w, mss = ourMss), rec)
    }

    private fun trySendToApp() {
        if (state != State.ESTABLISHED) return
        while (true) {
            val inFlight = sndNxt - sndUna
            val unsent = toApp.size - inFlight
            if (unsent <= 0) break
            val wnd = appWnd - inFlight
            if (wnd <= 0) { if (rtoAt == 0L) rtoAt = eng.now + rto; break }
            val n = minOf(unsent, wnd, sendMss)
            val w = window()
            lastAdvertised = w
            eng.writeTun(
                Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, sndNxt, rcvNxt, TCP_ACK or TCP_PSH, w,
                    toApp.buf, toApp.start + inFlight, n),
                rec,
            )
            sndNxt += n
            if (rtoAt == 0L) rtoAt = eng.now + rto
        }
        if (remoteEof && !finSent && toApp.size == sndNxt - sndUna) {
            finSeq = sndNxt
            finSent = true
            eng.writeTun(Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, finSeq, rcvNxt, TCP_FIN or TCP_ACK, window()), rec)
            if (rtoAt == 0L) rtoAt = eng.now + rto
        }
    }

    private fun updateInterest() {
        val k = selKey ?: return
        if (!k.isValid || state == State.CONNECTING) return
        var ops = 0
        if (!remoteEof && toApp.free > 0) ops = ops or SelectionKey.OP_READ
        if (toRemote.size > 0) ops = ops or SelectionKey.OP_WRITE
        try { k.interestOps(ops) } catch (_: Exception) {}
    }

    private fun maybeFinish() {
        if (appFin && outShut && remoteEof && finAcked) close()
    }

    // ---- timers / control ------------------------------------------------------------------

    /** Called from the engine tick. */
    fun onTimer(now: Long) {
        when (state) {
            State.CONNECTING -> if (now - createdAt > CONNECT_TIMEOUT_MS) { Log.d(TAG, "connect timeout ${rec.dstIp}:${rec.dstPort}"); connectFailed() }
            State.SYN_RCVD -> if (rtoAt != 0L && now >= rtoAt) {
                if (++retries > 5) { abort(); return }
                rto = minOf(rto * 2, RTO_MAX)
                sendSynAck()
                rtoAt = now + rto
            }
            State.ESTABLISHED -> {
                if (rtoAt != 0L && now >= rtoAt) {
                    val outstanding = sndNxt != sndUna || (finSent && !finAcked)
                    rtoAt = 0
                    if (outstanding) {
                        if (++retries > MAX_RETRIES) { abort(); return }
                        rto = minOf(rto * 2, RTO_MAX)
                        sndNxt = sndUna // go-back-N
                        finSent = false
                        trySendToApp()
                    } else if (toApp.size > 0) {
                        // Zero-window probe: one byte past the window.
                        if (++retries > MAX_PROBES) { abort(); return }
                        rto = minOf(rto * 2, RTO_MAX)
                        eng.writeTun(Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, sndNxt, rcvNxt, TCP_ACK, window(), toApp.buf, toApp.start, 1), rec)
                        sndNxt += 1
                    }
                    if (rtoAt == 0L && (sndNxt != sndUna || (finSent && !finAcked))) rtoAt = now + rto
                }
                val halfClosed = appFin || remoteEof
                val idle = now - lastActivity
                if (idle > (if (halfClosed) HALF_CLOSED_IDLE_MS else IDLE_MS)) abort()
            }
            State.CLOSED -> {}
        }
    }

    /** Refuse the flow mid-stream (rule change or late SNI/Host match). */
    fun block(reason: BlockReason, threat: ThreatMatch?) {
        if (state == State.CLOSED) return
        rec.block(reason, threat)
        abort()
    }

    /** RST toward the app and close upstream. */
    fun abort() {
        if (state == State.CLOSED) return
        if (state == State.CONNECTING) {
            eng.writeTun(Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, 0, rcvNxt, TCP_RST or TCP_ACK, 0), null)
        } else {
            eng.writeTun(Packets.buildTcp(ver, remAddr, appAddr, remPort, appPort, curSeq(), rcvNxt, TCP_RST or TCP_ACK, 0), null)
        }
        close()
    }

    fun close(error: Boolean = false) {
        if (state == State.CLOSED) return
        state = State.CLOSED
        try { selKey?.cancel() } catch (_: Exception) {}
        try {
            channel?.let { ch ->
                if (!appFin || !remoteEof) runCatching { ch.socket().setSoLinger(true, 0) } // abortive close upstream
                ch.close()
            }
        } catch (_: IOException) {}
        channel = null
        toApp.discard(toApp.size)
        toRemote.discard(toRemote.size)
        sniffBuf = null
        rec.finish(error)
        eng.onTcpClosed(this)
    }

    companion object {
        private const val TAG = "MurmurTcp"
        const val TO_REMOTE_MAX = 64 * 1024
        const val TO_APP_MAX = 192 * 1024
        private const val RTO_MIN = 500L
        private const val RTO_MAX = 16_000L
        private const val MAX_RETRIES = 8
        private const val MAX_PROBES = 30
        private const val CONNECT_TIMEOUT_MS = 20_000L
        private const val IDLE_MS = 30 * 60_000L
        private const val HALF_CLOSED_IDLE_MS = 90_000L
    }
}
