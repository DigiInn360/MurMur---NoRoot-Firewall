package app.murmur.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.murmur.ui.theme.BoardCondensed
import app.murmur.ui.theme.Brand

/**
 * SIGNATURE MOVE, tile edition: a Solari split-flap display. Each character sits on its own
 * dark tile with a hinge line; when it changes, the tile folds down (rotationX) and the new
 * character falls into place, characters staggered left to right like a real board.
 * Use for the few headline values on a screen (clock, live counters, protection status).
 */
@Composable
fun SplitFlapDisplay(
    text: String,
    modifier: Modifier = Modifier,
    tileWidth: Dp = 26.dp,
    tileHeight: Dp = 38.dp,
    fontSize: TextUnit = 26.sp,
    ink: Color = Color(0xFFF2F4F7),
    face: Color = Brand.FlapFace,
    accentIndex: Set<Int> = emptySet(),
    accent: Color = Brand.RedLift,
    minChars: Int = 0,
) {
    val padded = text.padStart(minChars)
    Row(
        modifier.clearAndSetSemantics { contentDescription = text.trim() },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        padded.forEachIndexed { i, ch ->
            FlapTile(ch, i, tileWidth, tileHeight, fontSize, if (i in accentIndex) accent else ink, face)
        }
    }
}

@Composable
private fun FlapTile(ch: Char, index: Int, w: Dp, h: Dp, fontSize: TextUnit, ink: Color, face: Color) {
    val reduced = reducedMotion()
    var shown by remember { mutableStateOf(ch) }
    val target by rememberUpdatedState(ch)
    val rot = remember { Animatable(0f) }
    // One flip at a time, always toward the LATEST value. Restarting on every change starved
    // fast counters (bytes update 4x/s), leaving stale characters on some tiles.
    LaunchedEffect(Unit) {
        snapshotFlow { target }.conflate().collect {
            if (target == shown) { rot.snapTo(0f); return@collect }
            if (reduced) { shown = target; return@collect }
            delay(index * 28L)
            rot.animateTo(-90f, tween(90))
            shown = target
            rot.snapTo(90f)
            rot.animateTo(0f, tween(140, easing = MotionTokens.EaseOut))
        }
    }
    Box(
        Modifier
            .width(w).height(h)
            .graphicsLayer { rotationX = rot.value; cameraDistance = 12f * density }
            .clip(MaterialTheme.shapes.extraSmall)
            .background(face)
            .drawBehind {
                // Hinge gap sits BEHIND the glyph so it never reads as a strikethrough.
                val y = size.height / 2f
                drawLine(Brand.FlapHinge, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f * density)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            shown.toString(),
            color = ink,
            fontFamily = BoardCondensed,
            fontWeight = FontWeight.SemiBold,
            fontSize = fontSize,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
        )
    }
}
