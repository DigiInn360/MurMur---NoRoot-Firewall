package app.murmur.ui.board

import androidx.compose.runtime.Immutable
import app.murmur.core.model.ConnStatus
import app.murmur.core.model.Connection

internal enum class StatusFilter { ALL, LIVE, CANCELLED, THREATS }
internal enum class GroupBy { TIME, APP, DOMAIN }

@Immutable
internal data class BoardFilter(
    val query: String = "",
    val status: StatusFilter = StatusFilter.ALL,
    /** Transport name ("TCP") or application protocol ("HTTPS"). */
    val protocol: String? = null,
    /** [appKey] of the selected app. */
    val app: String? = null,
    /** Only the first connection to each destination this session. */
    val newOnly: Boolean = false,
) {
    val isActive: Boolean get() = query.isNotBlank() || status != StatusFilter.ALL || protocol != null || app != null || newOnly
}

internal fun Connection.appKey(): String = packageName ?: "uid:$uid"

internal enum class SectionKind { PINNED, ALL, APP, DOMAIN }

@Immutable
internal data class Section(
    val key: String,
    val kind: SectionKind,
    val title: String?,
    val packageName: String?,
    val rows: List<Connection>,
) {
    val totalBytes: Long get() = rows.sumOf { it.totalBytes }
}

/** Ids of the earliest connection to each destination in [all]: the board's "new destination" sightings. */
internal fun firstSightings(all: List<Connection>): Set<Long> {
    val first = HashMap<String, Connection>(all.size)
    for (c in all) {
        val prev = first[c.destinationLabel]
        if (prev == null || c.firstSeen < prev.firstSeen) first[c.destinationLabel] = c
    }
    return first.values.mapTo(HashSet(first.size)) { it.id }
}

internal fun Connection.matches(f: BoardFilter, firsts: Set<Long>): Boolean {
    when (f.status) {
        StatusFilter.ALL -> Unit
        StatusFilter.LIVE -> if (status != ConnStatus.ACTIVE) return false
        StatusFilter.CANCELLED -> if (status != ConnStatus.BLOCKED) return false
        StatusFilter.THREATS -> if (threat == null) return false
    }
    if (f.protocol != null && proto.name != f.protocol && l7 != f.protocol) return false
    if (f.app != null && appKey() != f.app) return false
    if (f.newOnly && id !in firsts) return false
    val q = f.query.trim()
    if (q.isNotEmpty()) {
        val hit = sequenceOf(domain, dstIp, appLabel, packageName, l7, countryCode, dstPort.toString(), threat?.listName)
            .any { it != null && it.contains(q, ignoreCase = true) }
        if (!hit) return false
    }
    return true
}

internal fun buildSections(
    all: List<Connection>,
    filter: BoardFilter,
    group: GroupBy,
    pins: Set<String>,
): List<Section> {
    val firsts = if (filter.newOnly) firstSightings(all) else emptySet()
    val rows = if (filter.isActive) all.filter { it.matches(filter, firsts) } else all
    if (rows.isEmpty()) return emptyList()
    val out = ArrayList<Section>()
    if (pins.isNotEmpty()) {
        val latest = LinkedHashMap<String, Connection>()
        for (c in rows) if (c.destinationLabel in pins && c.destinationLabel !in latest) latest[c.destinationLabel] = c
        if (latest.isNotEmpty()) out += Section("pinned", SectionKind.PINNED, null, null, latest.values.toList())
    }
    when (group) {
        GroupBy.TIME -> out += Section("all", SectionKind.ALL, null, null, rows)
        GroupBy.APP -> rows.groupBy { it.appKey() }.forEach { (k, list) ->
            val first = list.first()
            out += Section("app:$k", SectionKind.APP, first.appLabel ?: first.packageName, first.packageName, list)
        }
        GroupBy.DOMAIN -> rows.groupBy { it.destinationLabel }.forEach { (k, list) ->
            out += Section("dst:$k", SectionKind.DOMAIN, k, null, list)
        }
    }
    return out
}

/** Protocol options present in the data: transports first, then application protocols. */
internal fun protocolOptions(all: List<Connection>): List<String> {
    val transports = all.mapTo(LinkedHashSet()) { it.proto.name }.sorted()
    val l7 = all.mapNotNullTo(LinkedHashSet()) { it.l7 }.filter { it !in transports }.sorted()
    return transports + l7
}

/** Apps present in the data, by label. */
internal fun appOptions(all: List<Connection>): List<Pair<String, String>> =
    all.associateBy({ it.appKey() }, { it.appLabel ?: it.packageName ?: "uid ${it.uid}" })
        .toList().sortedBy { it.second.lowercase() }
