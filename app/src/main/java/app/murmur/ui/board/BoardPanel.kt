@file:OptIn(ExperimentalLayoutApi::class)

package app.murmur.ui.board

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.murmur.R
import app.murmur.core.model.CapturePhase
import app.murmur.core.model.CaptureState
import app.murmur.ui.components.BoardHeader
import app.murmur.ui.components.DigiInnMark
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.components.SplitFlapDisplay
import app.murmur.ui.components.StatusTag
import app.murmur.ui.components.TagKind
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.Brand
import app.murmur.ui.theme.NightSignals
import app.murmur.ui.theme.signals
import kotlinx.coroutines.delay
import java.text.NumberFormat

/*
 * The station board: the top panel of the Board screen. A split-flap clock, the capture
 * status with a live pulse, and the session counters as flap tiles. It is a board panel,
 * not a row of metric cards: one band, figures on tiles, column words above them.
 */

/** Flap tiles are fixed boxes; grow them with the user's font scale so glyphs never clip. */
@Composable
internal fun flapScale(max: Float = 1.35f): Float = LocalDensity.current.fontScale.coerceIn(1f, max)

/** Wall clock that ticks on the minute boundary. */
@Composable
internal fun rememberMinuteClock(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        val n = System.currentTimeMillis()
        value = n
        delay(60_000 - n % 60_000 + 50)
    }
}

private val intFmt: NumberFormat get() = NumberFormat.getIntegerInstance()

/** "38.2MB": the board's byte figure without the space, so it sits on fewer tiles. */
private fun flapBytes(b: Long) = Format.bytes(b).replace(" ", "").uppercase()

private fun elapsedBoard(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return if (m < 60) "${m}M" else "${m / 60}H ${m % 60}M"
}

@Composable
internal fun StationPanel(
    state: CaptureState,
    liveCount: Int,
    showCounters: Boolean,
    modifier: Modifier = Modifier,
) {
    val s = MaterialTheme.signals
    val k = flapScale()
    val now by rememberMinuteClock()
    val reduced = reducedMotion()
    val clock = Format.time(now)

    val elapsed = state.startedAt?.let { elapsedBoard(now - it) } ?: elapsedBoard(0)
    val (word, wordColor) = when (state.phase) {
        CapturePhase.RUNNING -> stringResource(R.string.board_panel_watching) to s.go
        CapturePhase.STARTING -> stringResource(R.string.board_panel_starting) to s.inkMuted
        CapturePhase.STOPPING -> stringResource(R.string.board_panel_stopping) to s.inkMuted
        CapturePhase.STOPPED -> stringResource(R.string.board_panel_stopped) to s.inkMuted
        CapturePhase.ERROR -> stringResource(R.string.board_panel_error) to MaterialTheme.colorScheme.error
    }
    val sub = when (state.phase) {
        CapturePhase.RUNNING -> stringResource(R.string.board_panel_running_sub, elapsed, liveCount)
        else -> ""
    }
    val statusDesc = "$word. $sub"

    Column(modifier.fillMaxWidth()) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SplitFlapDisplay(
                        clock,
                        tileWidth = (28 * k).dp,
                        tileHeight = (42 * k).dp,
                        fontSize = 30.sp,
                        modifier = Modifier.clearAndSetSemantics {
                            contentDescription = "$clock"
                        },
                    )
                    Column(
                        Modifier.weight(1f).clearAndSetSemantics { contentDescription = statusDesc },
                        horizontalAlignment = Alignment.End,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (state.phase == CapturePhase.RUNNING) PulseDot(s.go, reduced)
                            FlipText(
                                word,
                                MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.08.em),
                                color = wordColor,
                            )
                        }
                        if (sub.isNotEmpty()) {
                            FlipText(sub, BoardText.figures, color = s.inkMuted)
                        }
                    }
                }
                if (showCounters) {
                    Spacer(Modifier.height(14.dp))
                    Counters(state, k)
                }
            }
        }
        HorizontalDivider(color = s.rule)
    }
}

@Composable
private fun Counters(state: CaptureState, k: Float) {
    val bytes = Format.bytes(state.bytesSent + state.bytesRecv)
    val desc = stringResource(R.string.board_sum_desc, state.connections, bytes, state.blocked, state.threats)
    // Flap faces are always the night-board navy, so tiles take night inks in both themes.
    val ink: Color? = null
    FlowRow(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = desc },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CounterCell(stringResource(R.string.board_panel_connections), intFmt.format(state.connections), 4, ink, k)
        CounterCell(stringResource(R.string.board_panel_data), flapBytes(state.bytesSent + state.bytesRecv), 6, ink, k)
        CounterCell(
            stringResource(R.string.board_panel_cancelled), intFmt.format(state.blocked), 3,
            if (state.blocked > 0) Brand.RedLift else ink, k,
        )
        if (state.threats > 0) {
            CounterCell(stringResource(R.string.board_panel_threats), intFmt.format(state.threats), 2, NightSignals.threat, k)
        }
    }
}

@Composable
private fun CounterCell(label: String, value: String, minChars: Int, ink: Color?, k: Float) {
    Column {
        Text(label, style = BoardText.tag, color = MaterialTheme.signals.inkMuted, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        if (ink == null) {
            SplitFlapDisplay(value, tileWidth = (16 * k).dp, tileHeight = (26 * k).dp, fontSize = 18.sp, minChars = minChars)
        } else {
            SplitFlapDisplay(value, tileWidth = (16 * k).dp, tileHeight = (26 * k).dp, fontSize = 18.sp, ink = ink, minChars = minChars)
        }
    }
}

/** Go-green dot with a slow radar ring while capture runs. A still dot when animations are off. */
@Composable
internal fun PulseDot(color: Color, reduced: Boolean, size: Dp = 10.dp) {
    if (reduced) {
        Canvas(Modifier.size(size)) { drawCircle(color) }
        return
    }
    val t = rememberInfiniteTransition(label = "pulse")
    val p by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "ring",
    )
    Canvas(Modifier.size(size * 2)) {
        val r = size.toPx() / 2f
        drawCircle(color.copy(alpha = (1f - p) * 0.45f), radius = r * (1f + 1.0f * p))
        drawCircle(color, radius = r)
    }
}

/* ------------------------------------------------------------------ stopped state */

private data class Ghost(val destination: String, val app: String, val kind: TagKind)

/** Example traffic for the ghost board. Data, not copy: these are real-looking hosts. */
private val ghosts = listOf(
    Ghost("graph.instagram.com", "Instagram", TagKind.LIVE),
    Ghost("ads.doubleclick.net", "Chrome", TagKind.CANCELLED),
    Ghost("api.spotify.com", "Spotify", TagKind.DONE),
    Ghost("app-measurement.com", "Flashlight", TagKind.CANCELLED),
    Ghost("mtalk.google.com", "Google Play services", TagKind.LIVE),
    Ghost("api.weather.com", "Weather", TagKind.DONE),
    Ghost("tracker.adjust.com", "Photo Editor", TagKind.CANCELLED),
    Ghost("chat.signal.org", "Signal", TagKind.LIVE),
    Ghost("i.ytimg.com", "YouTube", TagKind.DONE),
)

/**
 * The board before the first departure: DigiInn360 mark, a dimmed ghost board whose rows
 * flip through example destinations, one sentence, and the Start button.
 */
@Composable
internal fun StoppedState(error: String?, onStart: () -> Unit, modifier: Modifier = Modifier) {
    val reduced = reducedMotion()
    Column(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DigiInnMark(44.dp)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.board_empty_stopped_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(20.dp))
        GhostBoard(reduced, Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.board_empty_stopped_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.signals.inkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 340.dp),
        )
        if (error != null) {
            Spacer(Modifier.height(8.dp))
            Text(error, style = BoardText.data, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        val src = remember { MutableInteractionSource() }
        Button(
            onClick = onStart,
            interactionSource = src,
            modifier = Modifier.heightIn(min = 52.dp).pressScale(src, reduced),
            shape = MaterialTheme.shapes.small,
        ) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.board_empty_start))
        }
    }
}

@Composable
private fun GhostBoard(reduced: Boolean, modifier: Modifier = Modifier) {
    val desc = stringResource(R.string.board_ghost_desc)
    val now by rememberMinuteClock()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.clearAndSetSemantics { contentDescription = desc },
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            BoardHeader()
            HorizontalDivider(color = MaterialTheme.signals.rule)
            repeat(3) { i -> GhostRow(i, Format.time(now - i * 60_000L), reduced) }
        }
    }
}

@Composable
private fun GhostRow(row: Int, time: String, reduced: Boolean) {
    val s = MaterialTheme.signals
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        delay(row * 380L)
        while (true) { delay(2800); tick++ }
    }
    val g = ghosts[(tick * 3 + row) % ghosts.size]
    Column(Modifier.alpha(if (row == 0) 0.85f else 0.6f - row * 0.08f)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(time, style = BoardText.figures, color = s.inkMuted, modifier = Modifier.width(44.dp).padding(top = 2.dp))
            Column(Modifier.weight(1f)) {
                FlipText(g.destination, BoardText.destination, color = MaterialTheme.colorScheme.onSurface)
                FlipText(g.app, MaterialTheme.typography.bodyMedium, color = s.inkMuted)
            }
            StatusTag(g.kind)
        }
        if (row < 2) HorizontalDivider(color = s.rule, modifier = Modifier.padding(start = 72.dp))
    }
}

/* ------------------------------------------------------------------ live sweep */

/** Draws a short go-green segment travelling along a LIVE row's bottom rule. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLiveSweep(progress: Float, color: Color) {
    val start = 72.dp.toPx()
    val end = size.width - 16.dp.toPx()
    val w = end - start
    if (w <= 0f) return
    val seg = w * 0.22f
    val x = start - seg + (w + seg) * progress
    val x0 = maxOf(start, x)
    val x1 = minOf(end, x + seg)
    if (x1 <= x0) return
    val y = size.height - 1.dp.toPx()
    drawLine(color, Offset(x0, y), Offset(x1, y), strokeWidth = 2.dp.toPx())
}
