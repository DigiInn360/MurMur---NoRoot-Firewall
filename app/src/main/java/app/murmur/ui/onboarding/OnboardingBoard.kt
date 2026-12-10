package app.murmur.ui.onboarding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.murmur.R
import app.murmur.ui.components.BoardHeader
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.components.MotionTokens
import app.murmur.ui.components.SplitFlapDisplay
import app.murmur.ui.components.StatusTag
import app.murmur.ui.components.TagKind
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.delay

private data class Departure(
    val minutesAgo: Int,
    val destination: String,
    val app: String,
    val finalKind: TagKind,
    /** Right-hand figure while LIVE, then once the final status lands (bytes grow, or the protocol for a cancelled row). */
    val liveFigure: String,
    val finalFigure: String,
)

private val examples = listOf(
    Departure(2, "weather.example.com", "Weather", TagKind.DONE, "3.1 KB", "12.4 KB"),
    Departure(1, "ads.tracker.example", "Flashlight", TagKind.CANCELLED, "0 B", "HTTPS"),
    Departure(0, "c2.badhost.example", "Wallpapers", TagKind.THREAT, "0 B", "DNS"),
)

/** One frame of a row: what the flaps currently show. */
private data class RowState(val arrived: Boolean, val kind: TagKind)

/**
 * Onboarding's one authored moment: three example departures roll onto a small board, then the
 * tracker flips to CANCELLED and the bad host to THREAT. Plays once. With Remove animations on,
 * it renders the final board immediately. Purely illustrative, so TalkBack reads one summary.
 */
@Composable
fun OnboardingBoard(modifier: Modifier = Modifier) {
    val reduced = reducedMotion()
    val rows = remember {
        mutableStateListOf<RowState>().apply {
            examples.forEach { add(if (reduced) RowState(true, it.finalKind) else RowState(false, TagKind.LIVE)) }
        }
    }
    val headlineFinal = stringResource(R.string.onb_board_headline).uppercase()
    var headline by remember { mutableStateOf(if (reduced) headlineFinal else "") }
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        delay(250)
        headline = headlineFinal                      // the board title folds in, tile by tile
        delay(headlineFinal.length * 28L + 260)
        for (i in examples.indices) {               // destinations arrive, staggered like a board refresh
            rows[i] = rows[i].copy(arrived = true)
            delay(180)
        }
        delay(900)
        rows[1] = rows[1].copy(kind = examples[1].finalKind)   // tracker: CANCELLED
        delay(650)
        rows[2] = rows[2].copy(kind = examples[2].finalKind)   // bad host: THREAT
        delay(650)
        rows[0] = rows[0].copy(kind = examples[0].finalKind)   // weather finishes: DONE
    }

    val now = remember { System.currentTimeMillis() }
    val summary = stringResource(R.string.onb_board_a11y)
    Column(modifier) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { contentDescription = summary },
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val glyph = with(LocalDensity.current) { 20.dp.toSp() }
                    SplitFlapDisplay(
                        text = headline,
                        minChars = headlineFinal.length,
                        tileWidth = 20.dp,
                        tileHeight = 30.dp,
                        fontSize = glyph,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                BoardHeader()
                HorizontalDivider(color = MaterialTheme.signals.rule)
                examples.forEachIndexed { i, d ->
                    ExampleRow(d, rows[i], now - d.minutesAgo * 60_000L, last = i == examples.lastIndex)
                }
            }
        }
        Text(
            stringResource(R.string.onb_board_caption),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.signals.inkMuted,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
        )
    }
}

@Composable
private fun ExampleRow(d: Departure, state: RowState, time: Long, last: Boolean) {
    val s = MaterialTheme.signals
    val ink = MaterialTheme.colorScheme.onSurface
    val dim = state.kind == TagKind.CANCELLED || state.kind == TagKind.DONE
    val tagAlpha by animateFloatAsState(
        if (state.arrived) 1f else 0f,
        tween(MotionTokens.Flip, easing = MotionTokens.EaseOut),
        label = "tag",
    )
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            FlipText(
                if (state.arrived) Format.time(time) else "",
                BoardText.figures,
                color = s.inkMuted,
                modifier = Modifier.width(44.dp).padding(top = 2.dp),
            )
            Column(Modifier.weight(1f)) {
                FlipText(
                    if (state.arrived) d.destination else "",
                    BoardText.destination,
                    color = if (dim) ink.copy(alpha = 0.62f) else ink,
                )
                FlipText(
                    if (state.arrived) d.app else "",
                    MaterialTheme.typography.bodyMedium,
                    color = s.inkMuted,
                )
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.alpha(tagAlpha)) {
                StatusTag(state.kind)
                FlipText(
                    when {
                        !state.arrived -> ""
                        state.kind == d.finalKind -> d.finalFigure
                        else -> d.liveFigure
                    },
                    BoardText.figures,
                    color = s.inkMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        if (!last) HorizontalDivider(color = s.rule, modifier = Modifier.padding(start = 72.dp))
    }
}
