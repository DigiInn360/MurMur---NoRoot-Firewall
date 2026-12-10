package app.murmur.core.vpn

import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey

/**
 * One UDP "flow" (app socket -> destination). Bridged to a connected, protected [DatagramChannel].
 * DNS flows aimed at the in-tunnel resolver connect to the upstream resolver instead, while
 * replies keep the in-tunnel address as their source. A blocked flow has no channel and simply
 * swallows packets until it idles out.
 */
internal class UdpFlow(
    val key: FlowKey,
    val rec: ConnRecord,
    val ver: Int,
    val appAddr: ByteArray,
    val appPort: Int,
    /** Source address/port used for replies toward the app (the original destination). */
    val replyAddr: ByteArray,
    val replyPort: Int,
    val isDns: Boolean,
    var lastActivity: Long,
) {
    var channel: DatagramChannel? = null
    var selKey: SelectionKey? = null
    val blocked: Boolean get() = channel == null
    var gotReply = false

    fun closeChannel() {
        try { selKey?.cancel() } catch (_: Exception) {}
        try { channel?.close() } catch (_: Exception) {}
        selKey = null
        channel = null
    }
}
