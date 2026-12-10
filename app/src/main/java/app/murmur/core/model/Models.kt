package app.murmur.core.model

/** Transport protocol of a connection. */
enum class Proto { TCP, UDP, ICMP, OTHER }

/** Lifecycle of a connection as shown on the board. */
enum class ConnStatus { ACTIVE, CLOSED, BLOCKED, ERROR }

/** Why a connection was refused. Always shown to the user next to a blocked row. */
enum class BlockReason { APP_RULE, DOMAIN_RULE, THREAT, LOCKDOWN }

enum class IndicatorKind { DOMAIN, IP }

/** A hit against a threat list. [listName] is the human-readable source, shown verbatim (Principle 4). */
data class ThreatMatch(
    val listName: String,
    val indicator: String,
    val kind: IndicatorKind,
)

/**
 * One flow (5-tuple) observed by the capture engine.
 * Immutable snapshot: the engine publishes a new copy on every update.
 */
data class Connection(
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
    /** Hostname from DNS answers, SNI or HTTP Host, when known. */
    val domain: String?,
    /** Best-guess application protocol: "HTTPS", "HTTP", "DNS", "QUIC", "NTP", ... */
    val l7: String?,
    /** ISO-3166 alpha-2, when resolvable on-device. */
    val countryCode: String?,
    val firstSeen: Long,
    val lastSeen: Long,
    val bytesSent: Long,
    val bytesRecv: Long,
    val pktsSent: Long,
    val pktsRecv: Long,
    val status: ConnStatus,
    val blockReason: BlockReason? = null,
    val threat: ThreatMatch? = null,
    /** First bytes of outbound payload (max 512) for Pro mode's hex view. */
    val payloadHead: ByteArray? = null,
) {
    val destinationLabel: String get() = domain ?: dstIp
    val totalBytes: Long get() = bytesSent + bytesRecv
    override fun equals(other: Any?) = other is Connection && other.id == id && other.lastSeen == lastSeen && other.status == status && other.totalBytes == totalBytes && other.domain == domain && other.threat == threat
    override fun hashCode() = id.hashCode()
}

/** Installed app as the firewall sees it. Uid 0/1000 and similar are grouped as "System". */
data class AppInfo(
    val uid: Int,
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

enum class CapturePhase { STOPPED, STARTING, RUNNING, STOPPING, ERROR }

data class CaptureState(
    val phase: CapturePhase = CapturePhase.STOPPED,
    val startedAt: Long? = null,
    val bytesSent: Long = 0,
    val bytesRecv: Long = 0,
    val connections: Int = 0,
    val blocked: Int = 0,
    val threats: Int = 0,
    val error: String? = null,
)
