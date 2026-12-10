package app.murmur.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.murmur.R
import app.murmur.core.model.ConnStatus
import app.murmur.core.model.Connection
import app.murmur.ui.components.DigiInnMark
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.components.SplitFlapDisplay
import app.murmur.ui.components.TagKind
import app.murmur.ui.components.label
import app.murmur.ui.components.tagKind
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.Brand
import app.murmur.ui.theme.NightSignals
import app.murmur.ui.theme.signals

/**
 * The detail screen's header as a departure ticket: destination as the headline, the app
 * under it, a big split-flap status, then a perforated tear line and a stub of board cells
 * (platform, departed, data). The status flap is this screen's one authored moment.
 */
@Composable
internal fun DepartureTicket(c: Connection, modifier: Modifier = Modifier) {
    val s = MaterialTheme.signals
    val kind = c.tagKind()
    val band = MaterialTheme.colorScheme.surfaceContainer
    val ground = MaterialTheme.colorScheme.background
    val k = flapScale(1.25f)

    val word = when (kind) {
        TagKind.LIVE -> "LIVE"
        TagKind.DONE -> "DONE"
        TagKind.CANCELLED -> "CANCELLED"
        TagKind.THREAT -> if (c.status == ConnStatus.BLOCKED) "CANCELLED" else "THREAT"
        TagKind.ERROR -> "FAILED"
    }
    // Flap faces are night navy in both themes, so the flap takes night-board inks.
    val flapInk: Color? = when {
        word == "CANCELLED" -> Brand.RedLift
        kind == TagKind.THREAT -> NightSignals.threat
        kind == TagKind.LIVE -> NightSignals.go
        kind == TagKind.DONE || kind == TagKind.ERROR -> NightSignals.inkMuted
        else -> null
    }
    val statusDesc = stringResource(R.string.detail_ticket_status_desc, word.lowercase())

    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .background(band, MaterialTheme.shapes.large),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp)) {
            FlipText(
                c.destinationLabel,
                MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                buildString {
                    append(c.appLabel ?: c.packageName ?: "Unknown app")
                    Format.flag(c.countryCode)?.let { append("  ").append(it) }
                },
                style = MaterialTheme.typography.titleMedium,
                color = s.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            Box(Modifier.clearAndSetSemantics { contentDescription = statusDesc }) {
                if (flapInk == null) {
                    SplitFlapDisplay(word, tileWidth = (22 * k).dp, tileHeight = (34 * k).dp, fontSize = 24.sp)
                } else {
                    SplitFlapDisplay(word, tileWidth = (22 * k).dp, tileHeight = (34 * k).dp, fontSize = 24.sp, ink = flapInk)
                }
            }
            StatusNote(c)
        }

        Perforation(ground = ground, rule = s.rule)

        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        ) {
            val sub = listOfNotNull(c.l7, c.proto.name).distinct().joinToString(" · ")
            StubCell(stringResource(R.string.detail_ticket_platform), c.dstPort.toString(), sub, Modifier.weight(1f))
            CellRule()
            val end = if (c.status == ConnStatus.ACTIVE) System.currentTimeMillis() else c.lastSeen
            StubCell(
                stringResource(R.string.detail_ticket_departed),
                Format.time(c.firstSeen),
                Format.duration((end - c.firstSeen).coerceAtLeast(0)),
                Modifier.weight(1f).padding(start = 12.dp),
            )
            CellRule()
            StubCell(
                stringResource(R.string.detail_ticket_data),
                Format.bytes(c.totalBytes),
                pluralStringResource(R.plurals.detail_ticket_packets, (c.pktsSent + c.pktsRecv).toInt(), c.pktsSent + c.pktsRecv),
                Modifier.weight(1f).padding(start = 12.dp),
            )
        }
    }
}

/** Why the departure has this status. A cancelled one carries the DigiInn360 mark: protection acted. */
@Composable
private fun StatusNote(c: Connection) {
    val s = MaterialTheme.signals
    val reason = c.blockReason
    if (c.status == ConnStatus.BLOCKED) {
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DigiInnMark(20.dp)
            Text(
                if (reason != null) stringResource(R.string.detail_protected_reason, reason.label())
                else stringResource(R.string.detail_protected),
                style = MaterialTheme.typography.titleSmall,
                color = s.cancel,
            )
        }
    }
    c.threat?.let { t ->
        Spacer(Modifier.height(10.dp))
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text(stringResource(R.string.detail_threat_source, t.listName), style = MaterialTheme.typography.titleSmall, color = s.threat)
            Text(stringResource(R.string.detail_threat_indicator, t.indicator), style = MaterialTheme.typography.bodyMedium, color = s.inkMuted)
        }
    }
}

/** Tear line: dashed rule with half-circle notches cut into both edges of the ticket. */
@Composable
private fun Perforation(ground: Color, rule: Color) {
    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
        val r = 10.dp.toPx()
        val y = size.height / 2f
        drawLine(
            rule,
            Offset(r + 6.dp.toPx(), y),
            Offset(size.width - r - 6.dp.toPx(), y),
            strokeWidth = 1.5.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
        )
        drawCircle(ground, radius = r, center = Offset(0f, y))
        drawCircle(ground, radius = r, center = Offset(size.width, y))
    }
}

@Composable
private fun CellRule() {
    Box(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.signals.rule))
}

@Composable
private fun StubCell(label: String, value: String, sub: String, modifier: Modifier = Modifier) {
    val s = MaterialTheme.signals
    Column(modifier.padding(end = 8.dp).semantics(mergeDescendants = true) {}) {
        Text(label, style = BoardText.tag, color = s.inkMuted, maxLines = 1)
        FlipText(
            value,
            MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(sub, style = MaterialTheme.typography.bodySmall, color = s.inkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
