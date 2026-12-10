package app.murmur.core.vpn

import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import app.murmur.core.model.AppDirectory
import app.murmur.core.model.AppInfo
import app.murmur.core.model.PacketSink
import app.murmur.core.model.Proto
import app.murmur.core.net.Dns
import app.murmur.core.net.IpPacket
import app.murmur.core.net.OwnerResolver
import app.murmur.core.net.PROTO_ICMP
import app.murmur.core.net.PROTO_ICMPV6
import app.murmur.core.net.PROTO_TCP
import app.murmur.core.net.PROTO_UDP
import app.murmur.core.net.Packets
import app.murmur.core.net.Sniff
import app.murmur.core.net.TCP_ACK
import app.murmur.core.net.TCP_RST
import app.murmur.core.net.TCP_SYN
import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.channels.CancelledKeyException
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The user-space forwarding stack. Two threads:
 *  - reader: poll()+read() on the TUN fd, copies each packet into a bounded inbox;
 *  - engine: one NIO selector loop that owns every flow, all bookkeeping and all TUN writes.
 * Nothing here is touched from other threads except through [post], [stop] and the volatile
 * upstream-DNS address, so flow state needs no locks.
 */
internal class CaptureEngine(
    private val service: VpnService,
    private val tun: ParcelFileDescriptor,
    private val store: LiveConnectionStore,
    private val apps: AppDirectory,
    private val policy: Policy,
    private val sink: PacketSink,
    private val owners: OwnerResolver,
    private val options: EngineOptions,
    val mtu: Int,
    upstreamDns: String,
    private val onFatal: (String) -> Unit,
) {
    private class RawPacket(val buf: ByteArray, val len: Int, val tsMicros: Long)

    private class AppAgg(val uid: Int, val pkg: String?, val label: String?) {
        var sent = 0L; var recv = 0L; var conns = 0; var blocked = 0
    }

    val selector: Selector = Selector.open()
    /** Monotonic ms, refreshed each loop iteration (engine thread). */
    var now: Long = SystemClock.elapsedRealtime()
        private set
    private var wallNow: Long = System.currentTimeMillis()

    private val fd = tun.fileDescriptor
    private val inbox = ArrayBlockingQueue<RawPacket>(INBOX_MAX)
    private val tasks = ConcurrentLinkedQueue<Runnable>()
    @Volatile private var running = false
    private var readerThread: Thread? = null
    private var engineThread: Thread? = null
    @Volatile private var upstream: InetAddress = resolveUpstream(upstreamDns)

    private val tcpFlows = HashMap<FlowKey, TcpFlow>()
    private val udpFlows = HashMap<FlowKey, UdpFlow>()
    private val dnsCache = Lru<String, String>(8192)
    private val recentRefused = Lru<String, ConnRecord>(512)
    private val dirty = ArrayList<ConnRecord>()
    private val dirtySink = DirtySink { dirty.add(it) }
    private val appAgg = HashMap<Int, AppAgg>()
    private var appAggChanged = false
    private val rxBuf: ByteBuffer = ByteBuffer.allocate(65_536)

    private var totalSent = 0L
    private var totalRecv = 0L
    private var connCount = 0
    private var blockedCount = 0
    private var threatCount = 0
    private var droppedInbox = 0L
    private var nextTick = 0L
    private var nextAppPublish = 0L

    private val wallBaseMicros = System.currentTimeMillis() * 1000
    private val nanoBase = System.nanoTime()
    private fun nowMicros() = wallBaseMicros + (System.nanoTime() - nanoBase) / 1000

    // ---- lifecycle -------------------------------------------------------------------------

    fun start() {
        running = true
        engineThread = Thread(::engineLoop, "murmur-engine").apply { isDaemon = true; start() }
        readerThread = Thread(::readerLoop, "murmur-tun-reader").apply { isDaemon = true; start() }
    }

    /** Stops both threads and closes every upstream socket. Blocks up to ~3s; call off the main thread. */
    fun stop() {
        if (!running) return
        running = false
        selector.wakeup()
        readerThread?.join(1500)
        engineThread?.join(2000)
    }

    fun post(task: Runnable) {
        tasks.add(task)
        selector.wakeup()
    }

    fun setUpstreamDns(ip: String) { upstream = resolveUpstream(ip) }

    /** The device switched networks: sockets on the old network are dead, so reset every flow now. */
    fun onNetworkChanged() = post {
        Log.i(TAG, "network changed: resetting ${tcpFlows.size} TCP / ${udpFlows.size} UDP flows")
        ArrayList(tcpFlows.values).forEach { it.abort() }
        ArrayList(udpFlows.values).forEach { closeUdp(it) }
    }

    /** Firewall or threat settings changed: refuse live flows that are now blocked. */
    fun onRulesChanged() = post {
        for (f in ArrayList(tcpFlows.values)) {
            if (f.state == TcpFlow.State.CLOSED || isFakeDns(f.key.dst)) continue
            val r = f.rec
            val d = policy.evaluate(r.packageName, r.uid, r.domain, r.dstIp)
            if (d.blocked) { f.block(d.reason!!, d.threat); countBlocked(r, d.threat != null) }
        }
        for (u in ArrayList(udpFlows.values)) {
            if (u.isDns || u.blocked) continue
            val r = u.rec
            val d = policy.evaluate(r.packageName, r.uid, r.domain, r.dstIp)
            if (d.blocked) { u.closeChannel(); r.block(d.reason!!, d.threat); countBlocked(r, d.threat != null) }
        }
    }

    // ---- threads ---------------------------------------------------------------------------

    private fun readerLoop() {
        val scratch = ByteArray(mtu + 256)
        val pfd = StructPollfd().apply { fd = this@CaptureEngine.fd; events = OsConstants.POLLIN.toShort() }
        val pollSet = arrayOf(pfd)
        while (running) {
            try {
                pfd.revents = 0
                if (Os.poll(pollSet, 400) <= 0) continue
                if ((pfd.revents.toInt() and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) != 0) {
                    throw IOException("TUN poll error ${pfd.revents}")
                }
                for (i in 0 until 64) {
                    val n = try {
                        Os.read(fd, scratch, 0, scratch.size)
                    } catch (e: ErrnoException) {
                        if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) 0 else throw e
                    }
                    if (n <= 0) break
                    val pkt = RawPacket(scratch.copyOf(n), n, nowMicros())
                    if (!inbox.offer(pkt)) droppedInbox++ else if (inbox.size == 1) selector.wakeup()
                }
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EINTR) continue
                if (running) { Log.e(TAG, "TUN read failed", e); running = false; selector.wakeup(); onFatal("Lost the VPN interface (${e.message})") }
            } catch (e: Exception) {
                if (running) { Log.e(TAG, "TUN reader crashed", e); running = false; selector.wakeup(); onFatal("Lost the VPN interface (${e.message})") }
            }
        }
    }

    private fun engineLoop() {
        try {
            while (running) {
                now = SystemClock.elapsedRealtime()
                val wait = (nextTick - now).coerceIn(1, TICK_MS)
                if (inbox.isEmpty() && tasks.isEmpty()) selector.select(wait) else selector.selectNow()
                if (!running) break
                now = SystemClock.elapsedRealtime()
                wallNow = System.currentTimeMillis()

                val keys = selector.selectedKeys().iterator()
                while (keys.hasNext()) {
                    val k = keys.next(); keys.remove()
                    try { dispatch(k) } catch (e: CancelledKeyException) { /* flow closed meanwhile */ }
                    catch (e: Exception) { Log.w(TAG, "socket event failed", e) }
                }
                while (true) {
                    val t = tasks.poll() ?: break
                    try { t.run() } catch (e: Exception) { Log.w(TAG, "task failed", e) }
                }
                var budget = 4096
                while (budget-- > 0) {
                    val p = inbox.poll() ?: break
                    try { onTunPacket(p) } catch (e: Exception) { Log.w(TAG, "packet handling failed", e) }
                }
                if (now >= nextTick) {
                    tick()
                    nextTick = now + TICK_MS
                }
            }
        } catch (e: Throwable) {
            Log.e(TAG, "engine loop crashed", e)
            if (running) { running = false; onFatal("Capture engine stopped (${e.javaClass.simpleName})") }
        } finally {
            shutdownFlows()
        }
    }

    private fun shutdownFlows() {
        for (f in ArrayList(tcpFlows.values)) runCatching { f.close() }
        for (u in ArrayList(udpFlows.values)) runCatching { closeUdp(u) }
        tcpFlows.clear(); udpFlows.clear()
        runCatching { publishDirty() }
        runCatching { publishApps() }
        runCatching { selector.close() }
        inbox.clear()
        Log.i(TAG, "engine stopped; inbox drops=$droppedInbox")
    }

    private fun dispatch(k: SelectionKey) {
        if (!k.isValid) return
        when (val a = k.attachment()) {
            is TcpFlow -> {
                val ready = k.readyOps()
                if (ready and SelectionKey.OP_CONNECT != 0) a.onConnectable()
                if (a.state != TcpFlow.State.CLOSED && k.isValid && ready and SelectionKey.OP_READ != 0) a.onReadable()
                if (a.state != TcpFlow.State.CLOSED && k.isValid && ready and SelectionKey.OP_WRITE != 0) a.onWritable()
            }
            is UdpFlow -> if (k.isReadable) onUdpReadable(a)
        }
    }

    // ---- periodic work -----------------------------------------------------------------------

    private fun tick() {
        for (f in ArrayList(tcpFlows.values)) f.onTimer(now)
        val it = udpFlows.values.iterator()
        while (it.hasNext()) {
            val u = it.next()
            val limit = when {
                u.blocked -> UDP_BLOCKED_IDLE_MS
                u.isDns -> if (u.gotReply) DNS_DONE_IDLE_MS else DNS_IDLE_MS
                else -> UDP_IDLE_MS
            }
            if (now - u.lastActivity > limit) {
                u.closeChannel()
                u.rec.finish()
                it.remove()
            }
        }
        publishDirty()
        if (now >= nextAppPublish) { publishApps(); nextAppPublish = now + 1000 }
        val s = store.state.value
        if (s.bytesSent != totalSent || s.bytesRecv != totalRecv || s.connections != connCount || s.blocked != blockedCount || s.threats != threatCount) {
            store.updateState { it.copy(bytesSent = totalSent, bytesRecv = totalRecv, connections = connCount, blocked = blockedCount, threats = threatCount) }
        }
    }

    private fun publishDirty() {
        if (dirty.isEmpty()) return
        val out = ArrayList<app.murmur.core.model.Connection>(dirty.size)
        for (r in dirty) { r.dirty = false; out.add(r.snapshot()) }
        dirty.clear()
        store.publishAll(out)
    }

    private fun publishApps() {
        if (!appAggChanged) return
        appAggChanged = false
        store.setAppTraffic(
            appAgg.values.map { AppTraffic(it.uid, it.pkg, it.label, it.sent, it.recv, it.conns, it.blocked) }
                .sortedByDescending { it.totalBytes },
        )
    }

    // ---- packet path: from the TUN ---------------------------------------------------------

    private fun onTunPacket(raw: RawPacket) {
        if (sink.recording.value) safeSink(raw.buf, raw.len, raw.tsMicros)
        totalSent += raw.len
        val p = Packets.parse(raw.buf, raw.len) ?: return
        when (p.protocol) {
            PROTO_TCP -> onTcp(p)
            PROTO_UDP -> onUdp(p)
            PROTO_ICMP, PROTO_ICMPV6 -> onIcmp(p)
        }
    }

    private fun onTcp(p: IpPacket) {
        val key = FlowKey(PROTO_TCP, p.src, p.srcPort, p.dst, p.dstPort)
        tcpFlows[key]?.let { f ->
            accountOut(f.rec, p.length)
            f.onAppPacket(p)
            return
        }
        if (p.has(TCP_RST)) return
        if (!p.has(TCP_SYN) || p.has(TCP_ACK)) {
            // Segment for a flow we don't know (e.g. from before a restart): make the app give up quickly.
            writeTun(Packets.buildRstFor(p), null)
            return
        }
        val fake = isFakeDns(p.dst)
        if (fake && p.dstPort != 53) {
            // e.g. Private DNS probing port 853 on our resolver: refuse so Android falls back to plain DNS we can see.
            writeTun(Packets.buildRstFor(p), null)
            return
        }
        val dstIp = Packets.ipToString(p.dst)
        val uid = owners.ownerUid(PROTO_TCP, p.ipVersion, p.src, p.srcPort, p.dst, p.dstPort)
        val app = appFor(uid)
        val domain = if (fake) null else dnsCache[dstIp]
        val l7 = if (fake) "DNS" else Sniff.l7ForPorts(PROTO_TCP, p.dstPort, p.srcPort)
        val d = policy.evaluate(app?.packageName, uid, domain, if (fake) null else dstIp)
        if (d.blocked) {
            writeTun(Packets.buildRstFor(p), null)
            refused(Proto.TCP, p, uid, app, dstIp, domain, l7, d)
            return
        }
        if (tcpFlows.size >= MAX_TCP_FLOWS) {
            Log.w(TAG, "TCP flow table full; refusing $dstIp:${p.dstPort}")
            writeTun(Packets.buildRstFor(p), null)
            return
        }
        val rec = newRecord(Proto.TCP, p, uid, app, dstIp)
        rec.domain = domain
        rec.l7 = l7
        if (d.threat != null) { rec.threat = d.threat; threatCount++ }
        accountOut(rec, p.length)
        val flow = TcpFlow(this, key, rec, p.ipVersion, p.src, p.srcPort, p.dst, p.dstPort, p.tcpSeq, p.tcpMss, p.tcpWindow, now)
        tcpFlows[key] = flow
        val target = if (fake) InetSocketAddress(upstream, 53) else InetSocketAddress(InetAddress.getByAddress(p.dst), p.dstPort)
        flow.open(target)
    }

    private fun onUdp(p: IpPacket) {
        val key = FlowKey(PROTO_UDP, p.src, p.srcPort, p.dst, p.dstPort)
        val flow = udpFlows[key] ?: newUdpFlow(p, key) ?: return
        flow.lastActivity = now
        accountOut(flow.rec, p.length)
        if (flow.isDns && handleDnsQuery(flow, p)) return
        val ch = flow.channel ?: return // blocked or failed: swallow
        if (flow.rec.payloadHeadSize < ConnRecord.MAX_HEAD) flow.rec.addPayload(p.buf, p.payloadOffset, p.payloadLength)
        try {
            ch.write(ByteBuffer.wrap(p.buf, p.payloadOffset, p.payloadLength))
        } catch (e: IOException) {
            Log.d(TAG, "udp send ${flow.rec.dstIp}:${flow.rec.dstPort} failed: ${e.message}")
            flow.rec.finish(error = true)
            flow.closeChannel()
        }
    }

    private fun newUdpFlow(p: IpPacket, key: FlowKey): UdpFlow? {
        val fake = isFakeDns(p.dst)
        if (fake && p.dstPort != 53) return null
        val isDns = p.dstPort == 53
        val dstIp = Packets.ipToString(p.dst)
        val uid = owners.ownerUid(PROTO_UDP, p.ipVersion, p.src, p.srcPort, p.dst, p.dstPort)
        val app = appFor(uid)
        val rec = newRecord(Proto.UDP, p, uid, app, dstIp)
        rec.l7 = if (isDns) "DNS" else Sniff.udpL7(p.buf, p.payloadOffset, p.payloadLength, p.dstPort) ?: Sniff.l7ForPorts(PROTO_UDP, p.dstPort, p.srcPort)
        val flow = UdpFlow(key, rec, p.ipVersion, p.src, p.srcPort, p.dst, p.dstPort, isDns, now)
        if (udpFlows.size >= MAX_UDP_FLOWS) evictOldestUdp()
        udpFlows[key] = flow
        if (!isDns) {
            val domain = dnsCache[dstIp]
            rec.domain = domain
            val d = policy.evaluate(app?.packageName, uid, domain, dstIp)
            if (d.threat != null) { rec.threat = d.threat; threatCount++ }
            if (d.blocked) {
                rec.block(d.reason!!, d.threat)
                countBlocked(rec, false)
                return flow // channel-less tombstone swallows the rest
            }
        }
        try {
            val ch = DatagramChannel.open()
            ch.configureBlocking(false)
            if (!protect(ch.socket())) { ch.close(); throw IOException("protect() refused") }
            ch.connect(if (fake) InetSocketAddress(upstream, 53) else InetSocketAddress(InetAddress.getByAddress(p.dst), p.dstPort))
            flow.channel = ch
            flow.selKey = ch.register(selector, SelectionKey.OP_READ, flow)
        } catch (e: Exception) {
            Log.d(TAG, "udp open $dstIp:${p.dstPort} failed: ${e.message}")
            flow.closeChannel()
            rec.finish(error = true)
        }
        return flow
    }

    /** Returns true when the query was answered locally (blocked) and must not be forwarded. */
    private fun handleDnsQuery(flow: UdpFlow, p: IpPacket): Boolean {
        val q = Dns.parseQuestion(p.buf, p.payloadOffset, p.payloadLength) ?: return false
        val rec = flow.rec
        if (rec.domain == null) rec.domain = q.name
        if (rec.payloadHeadSize < ConnRecord.MAX_HEAD) rec.addPayload(p.buf, p.payloadOffset, p.payloadLength)
        val d = policy.evaluate(rec.packageName, rec.uid, q.name, null)
        if (d.threat != null && rec.threat == null) { rec.threat = d.threat; threatCount++; rec.touch() }
        if (!d.blocked) return false
        if (rec.blockReason == null) { rec.block(d.reason!!, d.threat); countBlocked(rec, false) }
        val resp = Dns.buildBlockedResponse(p.buf, p.payloadOffset, q, options.blockWithNxdomain.value)
        writeTun(Packets.buildUdp(flow.ver, flow.replyAddr, flow.appAddr, flow.replyPort, flow.appPort, resp, 0, resp.size), rec)
        return true
    }

    private fun onUdpReadable(flow: UdpFlow) {
        val ch = flow.channel ?: return
        val arr = rxBuf.array()
        val maxPayload = mtu - (if (flow.ver == 4) 20 else 40) - 8
        for (i in 0 until 32) {
            rxBuf.clear()
            val n = try {
                ch.read(rxBuf)
            } catch (e: IOException) {
                // ICMP port unreachable etc.
                flow.rec.finish(error = !flow.gotReply)
                flow.closeChannel()
                return
            }
            if (n <= 0) break
            flow.lastActivity = now
            flow.gotReply = true
            if (flow.isDns) onDnsResponse(flow, arr, n)
            if (n > maxPayload) continue // would need IP fragmentation toward the app; drop
            writeTun(Packets.buildUdp(flow.ver, flow.replyAddr, flow.appAddr, flow.replyPort, flow.appPort, arr, 0, n), flow.rec)
        }
    }

    private fun onDnsResponse(flow: UdpFlow, b: ByteArray, n: Int) {
        val r = Dns.parseResponse(b, 0, n) ?: return
        val name = r.question?.name ?: return
        for (a in r.answers) {
            val addr = a.address ?: continue
            if (addr.all { it.toInt() == 0 }) continue
            dnsCache[Packets.ipToString(addr)] = name
        }
        if (flow.rec.domain == null) flow.rec.domain = name
    }

    private fun onIcmp(p: IpPacket) {
        val echo = (p.protocol == PROTO_ICMP && p.icmpType == 8) || (p.protocol == PROTO_ICMPV6 && p.icmpType == 128)
        if (!echo) return // neighbour discovery, router solicitations, errors: kernel chatter
        // No raw sockets without root: record the ping so it is visible, but it cannot be forwarded.
        val dstIp = Packets.ipToString(p.dst)
        val k = "icmp|$dstIp"
        recentRefused[k]?.let { r ->
            if (wallNow - r.lastSeen < DEDUP_MS) { accountOut(r, p.length); return }
        }
        val rec = newRecord(Proto.ICMP, p, -1, null, dstIp)
        rec.l7 = "ICMP"
        rec.domain = dnsCache[dstIp]
        accountOut(rec, p.length)
        rec.finish()
        recentRefused[k] = rec
    }

    /** Records a refused flow, folding rapid retries to the same destination into one row. */
    private fun refused(proto: Proto, p: IpPacket, uid: Int, app: AppInfo?, dstIp: String, domain: String?, l7: String?, d: Decision) {
        val k = "${proto.ordinal}|$uid|$dstIp|${p.dstPort}"
        recentRefused[k]?.let { r ->
            if (wallNow - r.lastSeen < DEDUP_MS && r.blockReason == d.reason) { accountOut(r, p.length); return }
        }
        val rec = newRecord(proto, p, uid, app, dstIp)
        rec.domain = domain
        rec.l7 = l7
        rec.block(d.reason!!, d.threat)
        countBlocked(rec, d.threat != null)
        accountOut(rec, p.length)
        recentRefused[k] = rec
    }

    /** Called by [TcpFlow] with every in-order outbound payload chunk. */
    fun onOutboundPayload(flow: TcpFlow, b: ByteArray, off: Int, len: Int) {
        val rec = flow.rec
        if (rec.payloadHeadSize < ConnRecord.MAX_HEAD) rec.addPayload(b, off, len)
        if (flow.sniffDone) return
        val prev = flow.sniffBuf ?: return
        val take = minOf(len, SNIFF_MAX - prev.size)
        val buf = if (take > 0) prev.copyOf(prev.size + take).also { System.arraycopy(b, off, it, prev.size, take) } else prev
        flow.sniffBuf = buf
        when (val h = Sniff.tcpClientHello(buf, buf.size, rec.dstPort)) {
            Sniff.Hint.NeedMore -> if (buf.size >= SNIFF_MAX) finishSniff(flow, null, null)
            is Sniff.Hint.Found -> finishSniff(flow, h.l7, h.host)
        }
    }

    private fun finishSniff(flow: TcpFlow, l7: String?, host: String?) {
        flow.sniffDone = true
        flow.sniffBuf = null
        val rec = flow.rec
        if (l7 != null) rec.l7 = l7
        if (host == null || host == rec.domain) return
        rec.domain = host
        val d = policy.evaluate(rec.packageName, rec.uid, host, rec.dstIp)
        if (d.threat != null && rec.threat == null) { rec.threat = d.threat; threatCount++; rec.touch() }
        if (d.blocked) {
            Log.d(TAG, "late block of $host (${d.reason})")
            flow.block(d.reason!!, d.threat)
            countBlocked(rec, false)
        }
    }

    // ---- helpers ---------------------------------------------------------------------------

    fun protect(s: Socket): Boolean = service.protect(s)
    private fun protect(s: DatagramSocket): Boolean = service.protect(s)

    fun onTcpClosed(flow: TcpFlow) {
        if (tcpFlows[flow.key] === flow) tcpFlows.remove(flow.key)
    }

    private fun closeUdp(u: UdpFlow) {
        u.closeChannel()
        u.rec.finish()
        if (udpFlows[u.key] === u) udpFlows.remove(u.key)
    }

    private fun evictOldestUdp() {
        val oldest = udpFlows.values.minByOrNull { it.lastActivity } ?: return
        closeUdp(oldest)
    }

    /** Writes one packet toward the app. Accounts it to [rec] when given. */
    fun writeTun(pkt: ByteArray, rec: ConnRecord?) {
        if (pkt.size > mtu) return
        try {
            Os.write(fd, pkt, 0, pkt.size)
        } catch (e: ErrnoException) {
            return // EAGAIN: TUN queue full; TCP will retransmit, UDP is best effort
        } catch (e: Exception) {
            return
        }
        totalRecv += pkt.size
        if (rec != null) {
            rec.addIn(pkt.size, wallNow)
            agg(rec)?.let { it.recv += pkt.size; appAggChanged = true }
        }
        if (sink.recording.value) safeSink(pkt, pkt.size, nowMicros())
    }

    private fun safeSink(b: ByteArray, len: Int, ts: Long) {
        try { sink.onPacket(b, 0, len, ts) } catch (e: Exception) { Log.w(TAG, "packet sink failed", e) }
    }

    private fun accountOut(rec: ConnRecord, len: Int) {
        rec.addOut(len, wallNow)
        agg(rec)?.let { it.sent += len; appAggChanged = true }
    }

    private fun agg(rec: ConnRecord): AppAgg? = appAgg[rec.uid]

    private fun countBlocked(rec: ConnRecord, threat: Boolean) {
        blockedCount++
        if (threat) threatCount++
        appAgg[rec.uid]?.let { it.blocked++; appAggChanged = true }
    }

    private fun newRecord(proto: Proto, p: IpPacket, uid: Int, app: AppInfo?, dstIp: String): ConnRecord {
        val rec = ConnRecord(
            dirtySink, ConnIds.next(), uid, app?.packageName, app?.label, proto, p.ipVersion,
            Packets.ipToString(p.src), p.srcPort, dstIp, p.dstPort, wallNow,
        )
        rec.touch()
        connCount++
        val a = appAgg.getOrPut(uid) { AppAgg(uid, app?.packageName, app?.label) }
        a.conns++
        appAggChanged = true
        return rec
    }

    private fun appFor(uid: Int): AppInfo? {
        if (uid < 0) return null
        return try { apps.forUid(uid) } catch (e: Exception) { null }
    }

    private fun isFakeDns(a: ByteArray) = a.contentEquals(FAKE_DNS4_BYTES) || a.contentEquals(FAKE_DNS6_BYTES)

    companion object {
        private const val TAG = "MurmurEngine"
        const val TUN_ADDR4 = "10.111.0.2"
        const val TUN_ADDR6 = "fd00:6d75::2"
        const val FAKE_DNS4 = "10.111.0.53"
        const val FAKE_DNS6 = "fd00:6d75::53"
        private val FAKE_DNS4_BYTES = Packets.parseIp(FAKE_DNS4)!!
        private val FAKE_DNS6_BYTES = Packets.parseIp(FAKE_DNS6)!!
        private const val FALLBACK_DNS = "1.1.1.1"

        private const val INBOX_MAX = 8192
        private const val TICK_MS = 250L
        private const val MAX_TCP_FLOWS = 1500
        private const val MAX_UDP_FLOWS = 1024
        private const val UDP_IDLE_MS = 120_000L
        private const val UDP_BLOCKED_IDLE_MS = 30_000L
        private const val DNS_IDLE_MS = 15_000L
        private const val DNS_DONE_IDLE_MS = 3_000L
        private const val DEDUP_MS = 30_000L
        private const val SNIFF_MAX = 4096

        fun resolveUpstream(ip: String): InetAddress =
            InetAddress.getByAddress(Packets.parseIp(ip) ?: Packets.parseIp(FALLBACK_DNS)!!)
    }
}
