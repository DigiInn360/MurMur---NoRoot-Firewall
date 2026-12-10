package app.murmur.core.net

import android.net.ConnectivityManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Finds the uid that owns a local socket. API 29+: ConnectivityManager.getConnectionOwnerUid
 * (allowed for the active VPN app). API 26-28: /proc/net/{tcp,tcp6,udp,udp6}, cached briefly.
 * Returns -1 when unknown. Called on the engine thread only.
 */
class OwnerResolver(private val cm: ConnectivityManager?) {

    private class ProcEntry(val localPort: Int, val remotePort: Int, val uid: Int)

    private var tcpCache: List<ProcEntry> = emptyList()
    private var udpCache: List<ProcEntry> = emptyList()
    private var tcpReadAt = 0L
    private var udpReadAt = 0L

    fun ownerUid(proto: Int, ver: Int, src: ByteArray, srcPort: Int, dst: ByteArray, dstPort: Int): Int {
        if (proto != PROTO_TCP && proto != PROTO_UDP) return -1
        if (Build.VERSION.SDK_INT >= 29 && cm != null) {
            try {
                val local = InetSocketAddress(InetAddress.getByAddress(src), srcPort)
                val remote = InetSocketAddress(InetAddress.getByAddress(dst), dstPort)
                val uid = cm.getConnectionOwnerUid(proto, local, remote)
                if (uid >= 0) return uid
            } catch (e: Exception) {
                // SecurityException when we are not (or no longer) the active VPN.
                Log.d(TAG, "getConnectionOwnerUid failed: ${e.message}")
            }
            return -1
        }
        return procLookup(proto, srcPort, dstPort)
    }

    private fun procLookup(proto: Int, localPort: Int, remotePort: Int): Int {
        val now = SystemClock.elapsedRealtime()
        fun find(list: List<ProcEntry>): Int {
            for (e in list) if (e.localPort == localPort && (proto == PROTO_UDP || e.remotePort == remotePort || e.remotePort == 0)) return e.uid
            for (e in list) if (e.localPort == localPort) return e.uid
            return -1
        }
        if (proto == PROTO_TCP) {
            var uid = find(tcpCache)
            if (uid < 0 && now - tcpReadAt > 30) {
                tcpCache = readProc("tcp") + readProc("tcp6"); tcpReadAt = now
                uid = find(tcpCache)
            }
            return uid
        } else {
            var uid = find(udpCache)
            if (uid < 0 && now - udpReadAt > 30) {
                udpCache = readProc("udp") + readProc("udp6"); udpReadAt = now
                uid = find(udpCache)
            }
            return uid
        }
    }

    private fun readProc(name: String): List<ProcEntry> = try {
        File("/proc/net/$name").useLines { lines -> lines.drop(1).mapNotNull(::parseProcLine).toList() }
    } catch (e: Exception) {
        emptyList()
    }

    companion object {
        private const val TAG = "MurmurOwner"

        /** Parses one /proc/net/{tcp,udp}[6] row into (local port, remote port, uid). */
        private fun parseProcLine(line: String): ProcEntry? {
            val f = line.trim().split(Regex("\\s+"))
            if (f.size < 8) return null
            val lp = f[1].substringAfterLast(':', "").toIntOrNull(16) ?: return null
            val rp = f[2].substringAfterLast(':', "").toIntOrNull(16) ?: return null
            val uid = f[7].toIntOrNull() ?: return null
            return ProcEntry(lp, rp, uid)
        }

        /** Exposed for self-checks: returns Triple(localPort, remotePort, uid) or null. */
        fun parseProcLineForTest(line: String): Triple<Int, Int, Int>? =
            parseProcLine(line)?.let { Triple(it.localPort, it.remotePort, it.uid) }
    }
}
