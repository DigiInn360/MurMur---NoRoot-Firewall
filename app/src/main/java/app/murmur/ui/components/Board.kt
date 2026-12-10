package app.murmur.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.murmur.core.model.BlockReason
import app.murmur.core.model.ConnStatus
import app.murmur.core.model.Connection
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals

/**
 * SIGNATURE MOVE: split-flap text. When [text] changes, the old value rolls up and out
 * while the new one rolls in from below, clipped to its own line, like a flap on a
 * station board. Instant swap when the user has removed animations.
 */
@Composable
fun FlipText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    maxLines: Int = 1,
) {
    val reduced = reducedMotion()
    AnimatedContent(
        targetState = text,
        modifier = modifier.clipToBounds(),
        transitionSpec = {
            if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else (slideInVertically(tween(MotionTokens.Flip, easing = MotionTokens.EaseOut)) { it } + fadeIn(tween(MotionTokens.Flip / 2)))
                .togetherWith(slideOutVertically(tween(MotionTokens.Flip, easing = MotionTokens.EaseOut)) { -it } + fadeOut(tween(MotionTokens.Flip / 2)))
        },
        label = "flip",
    ) { value ->
        Text(value, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

enum class TagKind { LIVE, DONE, CANCELLED, THREAT, ERROR }

fun Connection.tagKind(): TagKind = when {
    threat != null && status == ConnStatus.BLOCKED -> TagKind.THREAT
    threat != null -> TagKind.THREAT
    status == ConnStatus.BLOCKED -> TagKind.CANCELLED
    status == ConnStatus.ACTIVE -> TagKind.LIVE
    status == ConnStatus.ERROR -> TagKind.ERROR
    else -> TagKind.DONE
}

fun BlockReason.label(): String = when (this) {
    BlockReason.APP_RULE -> "App blocked"
    BlockReason.DOMAIN_RULE -> "Domain blocked"
    BlockReason.THREAT -> "Threat list"
    BlockReason.LOCKDOWN -> "Lockdown"
}

/**
 * Status tag, the board's status column. Never colour alone: every tag has a word.
 */
@Composable
fun StatusTag(kind: TagKind, modifier: Modifier = Modifier) {
    val s = MaterialTheme.signals
    val (word, fg, bg) = when (kind) {
        TagKind.LIVE -> Triple("LIVE", s.go, Color.Transparent)
        TagKind.DONE -> Triple("DONE", s.inkMuted, Color.Transparent)
        TagKind.CANCELLED -> Triple("CANCELLED", s.onSignal, s.cancel)
        TagKind.THREAT -> Triple("THREAT", s.onSignal, s.threat)
        TagKind.ERROR -> Triple("FAILED", s.inkMuted, Color.Transparent)  // network failure, not a block: never brand red
    }
    Box(
        modifier
            .background(bg, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = if (bg == Color.Transparent) 0.dp else 6.dp, vertical = 2.dp)
    ) {
        FlipText(word, BoardText.tag, color = fg)
    }
}

/**
 * One departure-board row: TIME | DESTINATION (domain) over CARRIER (app) | PLATFORM (port/proto) | STATUS.
 * The shared row for every list of connections in the app.
 */
@Composable
fun BoardRow(
    c: Connection,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    pro: Boolean = false,
) {
    val s = MaterialTheme.signals
    val kind = c.tagKind()
    val dim = kind == TagKind.CANCELLED || kind == TagKind.DONE
    val ink = MaterialTheme.colorScheme.onSurface
    Column(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "${c.appLabel ?: "Unknown app"} to ${c.destinationLabel}, ${kind.name.lowercase()}"
            }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                Format.time(c.firstSeen),
                style = BoardText.figures,
                color = s.inkMuted,
                modifier = Modifier.width(44.dp).padding(top = 2.dp),
            )
            Column(Modifier.weight(1f)) {
                FlipText(
                    c.destinationLabel,
                    BoardText.destination,
                    color = if (dim) ink.copy(alpha = 0.62f) else ink,
                )
                Text(
                    buildString {
                        append(c.appLabel ?: c.packageName ?: "Unknown app")
                        Format.flag(c.countryCode)?.let { append("  ").append(it) }
                        if (pro) append("  ·  ").append(c.dstIp)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = s.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusTag(kind)
                FlipText(
                    if (kind == TagKind.CANCELLED || kind == TagKind.THREAT) (c.l7 ?: c.proto.name)
                    else Format.bytes(c.totalBytes),
                    BoardText.figures,
                    color = s.inkMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        HorizontalDivider(color = s.rule, modifier = Modifier.padding(start = 72.dp))
    }
}

/** Column header strip above a board list. */
@Composable
fun BoardHeader(modifier: Modifier = Modifier) {
    val s = MaterialTheme.signals
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("TIME", style = BoardText.tag, color = s.inkMuted, modifier = Modifier.width(44.dp))
        Text("DESTINATION", style = BoardText.tag, color = s.inkMuted, modifier = Modifier.weight(1f))
        Text("STATUS", style = BoardText.tag, color = s.inkMuted)
    }
}
