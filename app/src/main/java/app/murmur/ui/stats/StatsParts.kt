package app.murmur.ui.stats

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.murmur.MurmurApp
import app.murmur.ui.theme.BoardCondensed
import app.murmur.ui.theme.signals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

/*
 * Stats-local building blocks. Kept here (not borrowed from ui/shield) so the Stats screen owns
 * its own section rhythm.
 */

internal object StatFmt {
    fun count(n: Number): String = NumberFormat.getIntegerInstance().format(n)

    fun percent(part: Number, whole: Number): String {
        val w = whole.toDouble()
        if (w <= 0) return "0%"
        val f = part.toDouble() / w
        return NumberFormat.getPercentInstance().apply { maximumFractionDigits = if (f > 0 && f < 0.01) 1 else 0 }.format(f)
    }

    /** Localised country name from an ISO code, e.g. "DE" -> "Germany". */
    fun country(cc: String): String = Locale("", cc).getDisplayCountry(Locale.getDefault()).ifBlank { cc }

    fun plural(n: Int, one: String, many: String) = "${count(n)} ${if (n == 1) one else many}"
}

/** Section heading: board voice, 48dp tall so a trailing action fits. */
@Composable
internal fun StatSection(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 32.dp, bottom = 4.dp)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** Reading-voice explanation under a heading. */
@Composable
internal fun StatNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.signals.inkMuted,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
    )
}

/** App launcher icon, loaded off the main thread; a lettered square while loading or for system uids. */
@Composable
internal fun StatAppIcon(packageName: String?, label: String, size: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, packageName, px) {
        value = if (packageName == null) null else withContext(Dispatchers.IO) {
            runCatching { MurmurApp.container.apps.icon(packageName)?.toBitmap(px, px)?.asImageBitmap() }.getOrNull()
        }
    }
    val b = bitmap
    if (b != null) {
        Image(b, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(
            modifier.size(size).background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
                fontFamily = BoardCondensed,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.signals.inkMuted,
            )
        }
    }
}
