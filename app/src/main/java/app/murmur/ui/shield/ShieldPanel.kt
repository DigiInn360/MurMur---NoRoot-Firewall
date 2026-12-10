package app.murmur.ui.shield

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.murmur.R
import app.murmur.core.threat.ThreatListStatus
import app.murmur.ui.components.DigiInnMark
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.SplitFlapDisplay
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.theme.BoardPalette
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlin.math.cos
import kotlin.math.sin

/** What the shield is doing right now, as one board word. */
internal enum class ShieldState { PROTECTED, WATCHING, PAUSED, OFF }

/** Split-flap tiles grow with the font scale (to 1.3x) so the board word stays legible. */
@Composable
private fun flapScale(): Float = LocalDensity.current.fontScale.coerceIn(1f, 1.3f)

/** Field label on the board panel: condensed caps, muted. */
@Composable
private fun FieldLabel(text: String) {
    Text(text, style = BoardText.tag, color = MaterialTheme.signals.inkMuted, modifier = Modifier.padding(bottom = 6.dp))
}

/**
 * The brand's home on the Shield tab: the DigiInn360 mark inside a scanning ring, the state
 * as a split-flap word and the rule count as flap digits.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ShieldStatusPanel(
    state: ShieldState,
    activeRules: Int,
    enabledLists: Int,
    lastUpdated: Long?,
    updating: Boolean,
    hits: Int,
    onStartMonitoring: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val s = MaterialTheme.signals
    val fs = flapScale()
    val word = stringResource(
        when (state) {
            ShieldState.PROTECTED -> R.string.sh_state_protected
            ShieldState.WATCHING -> R.string.sh_state_watching
            ShieldState.PAUSED -> R.string.sh_state_paused
            ShieldState.OFF -> R.string.sh_state_off
        }
    )
    val body = stringResource(
        when (state) {
            ShieldState.PROTECTED -> R.string.sh_state_body_protected
            ShieldState.WATCHING -> R.string.sh_state_body_watching
            ShieldState.PAUSED -> R.string.sh_state_body_paused
            ShieldState.OFF -> R.string.sh_state_body_off
        }
    )
    val stateCd = stringResource(R.string.sh_state_cd, word.lowercase())
    // Off-state words sit dimmer on the tiles; tiles are always the navy board face, so the
    // night-board muted ink is the one that reads on them in both themes.
    val flapInk = if (state == ShieldState.PROTECTED || state == ShieldState.WATCHING) BoardPalette.NightInk else BoardPalette.NightInkMuted

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                ShieldRadar(active = state == ShieldState.PROTECTED, dim = state == ShieldState.OFF || state == ShieldState.PAUSED, size = 104.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.sh_panel_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = s.inkMuted,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            FieldLabel(stringResource(R.string.sh_field_status))
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite; contentDescription = stateCd }) {
                SplitFlapDisplay(
                    word.padEnd(9),
                    tileWidth = 22.dp * fs, tileHeight = 32.dp * fs, fontSize = 22.sp,
                    ink = flapInk,
                )
            }

            Spacer(Modifier.height(16.dp))
            FieldLabel(stringResource(R.string.sh_field_rules))
            FlowRow(
                verticalArrangement = Arrangement.Center,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SplitFlapDisplay(
                    ShieldFormat.count(activeRules),
                    tileWidth = 18.dp * fs, tileHeight = 28.dp * fs, fontSize = 19.sp,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                Text(
                    pluralStringResource(R.plurals.sh_from_lists, enabledLists, enabledLists),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }

            HorizontalDivider(color = s.rule, modifier = Modifier.padding(top = 16.dp, bottom = 12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    FlipText(
                        if (hits == 0) stringResource(R.string.sh_status_none)
                        else pluralStringResource(R.plurals.sh_status_hits, hits, hits),
                        MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                    )
                    FlipText(
                        when {
                            updating -> stringResource(R.string.sh_updating)
                            lastUpdated != null -> stringResource(R.string.sh_lists_updated, ShieldFormat.relative(lastUpdated))
                            else -> stringResource(R.string.sh_lists_builtin_only)
                        },
                        MaterialTheme.typography.bodySmall,
                        color = s.inkMuted,
                    )
                }
            }
            if (onStartMonitoring != null) {
                Button(
                    onClick = onStartMonitoring,
                    modifier = Modifier.padding(top = 12.dp).heightIn(min = 48.dp).fillMaxWidth(),
                ) { Text(stringResource(R.string.sh_start_monitoring)) }
            }
        }
    }
}

/**
 * Concentric board-dial ring around the DigiInn360 mark. While protection is on, a soft
 * sweep in DigiInn360 red turns once every 4.2s (linear: a constant scan, not an event).
 * Static when the user removed animations; no sweep at all when protection is not acting.
 */
@Composable
private fun ShieldRadar(active: Boolean, dim: Boolean, size: Dp) {
    val reduced = reducedMotion()
    Box(Modifier.size(size).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        if (active && !reduced) {
            val t = rememberInfiniteTransition(label = "shield-scan")
            val angle = t.animateFloat(0f, 360f, infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "sweep")
            RadarCanvas(active = true, dim = dim) { angle.value }
        } else {
            RadarCanvas(active = active, dim = dim) { 300f }
        }
        DigiInnMark(size * 0.44f, Modifier.padding(bottom = 1.dp))
    }
}

@Composable
private fun RadarCanvas(active: Boolean, dim: Boolean, angle: () -> Float) {
    val s = MaterialTheme.signals
    val ring = s.inkMuted.copy(alpha = if (dim) 0.25f else 0.45f)
    val sweep = s.cancel
    val disc = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxSize()) {
        val r = size.minDimension / 2f
        val dial = r - 8.dp.toPx()
        // Minute ticks, like a station clock: long every 30 degrees.
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0)
            val long = i % 5 == 0
            val inner = r - (if (long) 6.dp.toPx() else 3.dp.toPx())
            val c = cos(a).toFloat(); val sn = sin(a).toFloat()
            drawLine(
                ring,
                Offset(center.x + c * inner, center.y + sn * inner),
                Offset(center.x + c * r, center.y + sn * r),
                strokeWidth = if (long) 1.5.dp.toPx() else 1.dp.toPx(),
            )
        }
        drawCircle(disc, radius = dial * 0.7f)
        drawCircle(ring, radius = dial, style = Stroke(1.dp.toPx()))
        drawCircle(ring, radius = dial * 0.7f, style = Stroke(1.dp.toPx()))
        if (active) {
            rotate(angle()) {
                drawCircle(
                    Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1f to sweep.copy(alpha = 0.38f),
                        center = center,
                    ),
                    radius = dial,
                )
                drawLine(sweep, center, Offset(center.x + dial, center.y), strokeWidth = 1.5.dp.toPx())
            }
            drawCircle(disc, radius = dial * 0.62f)
        }
    }
}

/** Rounded group container for related rows (protection toggles, lists, explainer). */
@Composable
internal fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) { Column(content = content) }
}

@Composable
internal fun GroupDivider() {
    HorizontalDivider(color = MaterialTheme.signals.rule, modifier = Modifier.padding(start = 16.dp))
}

/** One threat list: name, status word, rule count and freshness, whole row toggles it. */
@Composable
internal fun ThreatListRow(status: ThreatListStatus, pro: Boolean, onToggle: (Boolean) -> Unit) {
    val s = MaterialTheme.signals
    val (word, wordColor) = when {
        status.updating -> stringResource(R.string.sh_word_updating) to s.inkMuted
        status.error != null && status.enabled -> stringResource(R.string.sh_word_failed) to s.cancel
        !status.enabled -> stringResource(R.string.sh_word_off) to s.inkMuted
        status.ruleCount == 0 -> stringResource(R.string.sh_word_pending) to s.inkMuted
        else -> stringResource(R.string.sh_word_active) to MaterialTheme.colorScheme.onSurface
    }
    val figures = buildString {
        if (status.ruleCount > 0 || status.builtIn) {
            append(pluralStringResource(R.plurals.sh_rules, status.ruleCount, ShieldFormat.count(status.ruleCount)))
        } else {
            append(stringResource(R.string.sh_never_downloaded))
        }
        when {
            status.builtIn -> append("  ·  ").append(stringResource(R.string.sh_ships_with_app))
            status.lastUpdated != null -> append("  ·  ").append(stringResource(R.string.sh_updated, ShieldFormat.relative(status.lastUpdated)))
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = status.enabled, role = Role.Switch, onValueChange = onToggle)
            .heightIn(min = 72.dp)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    status.def.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                FlipText(word, BoardText.tag, color = wordColor)
            }
            FlipText(figures, BoardText.figures, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 2.dp))
            Text(
                status.def.description,
                style = MaterialTheme.typography.bodyMedium,
                color = s.inkMuted,
                modifier = Modifier.padding(top = 4.dp),
            )
            status.error?.let {
                Text(
                    stringResource(R.string.sh_list_error, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (pro) {
                (status.def.url ?: status.def.homepage)?.let {
                    Text(it, style = BoardText.data, color = s.inkMuted, maxLines = 2, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
        Switch(checked = status.enabled, onCheckedChange = null)
    }
}

/** "How DigiInn360 Shield works": four plain facts, in the order a connection meets them. */
@Composable
internal fun HowShieldWorks() {
    val s = MaterialTheme.signals
    val steps: List<Triple<ImageVector, Int, Int>> = listOf(
        Triple(Icons.Outlined.CloudDownload, R.string.sh_how_1_title, R.string.sh_how_1_body),
        Triple(Icons.Outlined.PhoneAndroid, R.string.sh_how_2_title, R.string.sh_how_2_body),
        Triple(Icons.Outlined.Block, R.string.sh_how_3_title, R.string.sh_how_3_body),
        Triple(Icons.Outlined.CloudOff, R.string.sh_how_4_title, R.string.sh_how_4_body),
    )
    Group {
        steps.forEachIndexed { i, (icon, title, body) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    // The cancel step is the protection acting: the one place brand red belongs here.
                    tint = if (icon == Icons.Outlined.Block) s.cancel else s.inkMuted,
                    modifier = Modifier.padding(top = 2.dp).size(22.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        stringResource(body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = s.inkMuted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (i < steps.lastIndex) HorizontalDivider(color = s.rule, modifier = Modifier.padding(start = 54.dp))
        }
    }
}
