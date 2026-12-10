package app.murmur.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** One series of a stacked chart. Identity colour plus a word: the legend always names it. */
data class ChartSeries(val label: String, val color: Color)

/** One bar: one value per series (bottom-up), an optional x-axis tick, and its spoken/visible readout. */
data class ChartBar(val values: List<Double>, val axisLabel: String?, val readout: String) {
    val total: Double get() = values.sum()
}

/** Rounds an axis maximum up to 1/2/4/6/8/10 x 10^k so the midpoint tick is also round. */
fun niceCeil(v: Double): Double {
    if (v <= 0.0) return 1.0
    val mag = 10.0.pow(floor(log10(v)))
    for (m in doubleArrayOf(1.0, 2.0, 4.0, 6.0, 8.0, 10.0)) if (m * mag >= v - 1e-9) return m * mag
    return 10 * mag
}

/**
 * Stacked bar chart drawn on a Compose Canvas: labelled y axis (0, half, max), x ticks,
 * recessive grid, 2px surface gaps between stacked segments, rounded data-ends only at the top.
 * Touch or drag to read any bar; the readout above the plot is a polite live region so
 * TalkBack users hear what's selected, and [summary] describes the whole chart.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StackedBarChart(
    bars: List<ChartBar>,
    series: List<ChartSeries>,
    yLabel: (Double) -> String,
    summary: String,
    defaultReadout: String,
    modifier: Modifier = Modifier,
    height: Dp = 180.dp,
    maxBarWidth: Dp = 28.dp,
    minYMax: Double = 1.0,
    yTitle: String? = null,
    xTitle: String? = null,
) {
    val s = MaterialTheme.signals
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = s.inkMuted)
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    val baseline = MaterialTheme.colorScheme.outline
    var selected by remember(bars.size) { mutableStateOf<Int?>(null) }
    val sel = selected?.takeIf { it in bars.indices }

    val yMax = niceCeil(max(minYMax, bars.maxOfOrNull { it.total } ?: 0.0))
    val ticks = listOf(0.0, yMax / 2, yMax)
    val tickLayouts = ticks.map { measurer.measure(yLabel(it), labelStyle) }
    val axisLayouts = bars.map { b -> b.axisLabel?.let { measurer.measure(it, labelStyle) } }

    Column(modifier.fillMaxWidth()) {
        Text(
            sel?.let { bars[it].readout } ?: defaultReadout,
            style = BoardText.figures,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .heightIn(min = 24.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (yTitle != null) {
            Text(
                yTitle,
                style = MaterialTheme.typography.labelSmall,
                color = s.inkMuted,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp).clearAndSetSemantics {},
            )
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { contentDescription = summary }
                .pointerInput(bars.size) {
                    detectTapGestures { pos ->
                        val left = (tickLayouts.maxOf { it.size.width } + 8.dp.toPx())
                        val slot = (size.width - left) / bars.size.coerceAtLeast(1)
                        val i = ((pos.x - left) / slot).toInt().coerceIn(0, bars.lastIndex)
                        selected = if (selected == i) null else i
                    }
                }
                .pointerInput(bars.size) {
                    detectHorizontalDragGestures { change, _ ->
                        val left = (tickLayouts.maxOf { it.size.width } + 8.dp.toPx())
                        val slot = (size.width - left) / bars.size.coerceAtLeast(1)
                        selected = ((change.position.x - left) / slot).toInt().coerceIn(0, bars.lastIndex)
                    }
                }
        ) {
            if (bars.isEmpty()) return@Canvas
            val left = tickLayouts.maxOf { it.size.width } + 8.dp.toPx()
            val axisH = (axisLayouts.firstNotNullOfOrNull { it }?.size?.height ?: 0) + 6.dp.toPx()
            val top = tickLayouts.last().size.height / 2f
            val plotH = size.height - axisH - top
            val plotW = size.width - left
            val slot = plotW / bars.size
            val barW = min(max(1f, slot * 0.72f), maxBarWidth.toPx())
            val gap = 2f
            val radius = min(2.dp.toPx(), barW / 2)
            fun y(v: Double) = top + plotH - (v / yMax * plotH).toFloat()

            // grid + y labels
            ticks.forEachIndexed { i, t ->
                val yy = y(t)
                drawLine(if (i == 0) baseline else s.rule, Offset(left, yy), Offset(size.width, yy), strokeWidth = 1f)
                val l = tickLayouts[i]
                drawText(l, topLeft = Offset(left - 8.dp.toPx() - l.size.width, yy - l.size.height / 2f))
            }

            sel?.let { i ->
                drawRoundRect(highlight, Offset(left + i * slot, top), Size(slot, plotH), CornerRadius(2.dp.toPx()))
                val cx = left + i * slot + slot / 2
                drawLine(baseline, Offset(cx, top), Offset(cx, top + plotH), strokeWidth = 1.dp.toPx())
            }

            bars.forEachIndexed { i, bar ->
                val cx = left + i * slot + slot / 2
                val x0 = cx - barW / 2
                var acc = 0.0
                val lastNonZero = bar.values.indexOfLast { it > 0 }
                bar.values.forEachIndexed { si, v ->
                    if (v <= 0) return@forEachIndexed
                    val yTop = y(acc + v)
                    val yBottom = y(acc) - if (acc > 0) gap else 0f
                    acc += v
                    if (yBottom - yTop < 0.5f) return@forEachIndexed
                    val color = series.getOrNull(si)?.color ?: s.inkMuted
                    if (si == lastNonZero) {
                        val p = Path().apply {
                            addRoundRect(RoundRect(x0, yTop, x0 + barW, yBottom, CornerRadius(radius), CornerRadius(radius), CornerRadius.Zero, CornerRadius.Zero))
                        }
                        drawPath(p, color)
                    } else drawRect(color, Offset(x0, yTop), Size(barW, yBottom - yTop))
                }
                axisLayouts[i]?.let { l ->
                    val lx = (cx - l.size.width / 2f).coerceIn(left, size.width - l.size.width)
                    drawText(l, topLeft = Offset(lx, top + plotH + 4.dp.toPx()))
                }
            }
        }
        if (xTitle != null) {
            Text(
                xTitle,
                style = MaterialTheme.typography.labelSmall,
                color = s.inkMuted,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).clearAndSetSemantics {},
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
            )
        }
        if (series.size > 1) Legend(series, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Legend(series: List<ChartSeries>, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        series.forEach { sr ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(sr.color, MaterialTheme.shapes.extraSmall))
                Text(sr.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** 100% bar of parts of a whole (e.g. allowed / cancelled / threat), 2px surface gaps, square inner joins. */
@Composable
fun ShareBar(parts: List<Pair<Double, Color>>, modifier: Modifier = Modifier) {
    val total = parts.sumOf { it.first }
    val track = MaterialTheme.signals.rule
    Canvas(modifier.fillMaxWidth().height(14.dp)) {
        val r = CornerRadius(2.dp.toPx())
        if (total <= 0) { drawRoundRect(track, cornerRadius = r); return@Canvas }
        val visible = parts.filter { it.first > 0 }
        val gaps = 2f * (visible.size - 1)
        var x = 0f
        visible.forEach { (v, c) ->
            val w = max(2f, ((size.width - gaps) * (v / total)).toFloat())
            drawRoundRect(c, Offset(x, 0f), Size(w, size.height), r)
            x += w + 2f
        }
    }
}

/**
 * Ranked board row: rank figure, optional icon, name + detail, figure, then a share bar
 * (share of the session total, with the percentage written out so colour is never alone).
 * Whole row is the touch target when clickable.
 */
@Composable
fun RankRow(
    title: String,
    detail: AnnotatedString?,
    figure: String,
    fraction: Float,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    share: String? = null,
    leading: (@Composable () -> Unit)? = null,
    barColor: Color = Color.Unspecified,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val s = MaterialTheme.signals
    val ink = MaterialTheme.colorScheme.onSurface
    val bar = if (barColor == Color.Unspecified) ink.copy(alpha = 0.78f) else barColor
    Column(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, onClick = onClick) else Modifier)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (rank != null) {
                Text(
                    rank.toString().padStart(2, '0'),
                    style = BoardText.figures,
                    color = s.inkMuted,
                    modifier = Modifier.widthIn(min = 22.dp).clearAndSetSemantics {},
                )
            }
            leading?.invoke()
            Column(Modifier.weight(1f)) {
                Text(title, style = BoardText.destination, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = s.inkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(figure, style = BoardText.figures, color = ink)
                if (share != null) Text(share, style = MaterialTheme.typography.labelSmall, color = s.inkMuted)
            }
            trailing?.invoke()
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, start = if (rank != null) 34.dp else 0.dp)
                .height(4.dp)
                .background(s.rule, MaterialTheme.shapes.extraSmall)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0.015f, 1f))
                    .height(4.dp)
                    .background(bar, MaterialTheme.shapes.extraSmall)
            )
        }
    }
}

@Composable
fun RowRule() = HorizontalDivider(color = MaterialTheme.signals.rule, modifier = Modifier.padding(horizontal = 16.dp))
