package app.murmur.ui.shield

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.murmur.ui.theme.signals
import java.text.NumberFormat
import java.util.Locale

/*
 * Small building blocks shared by the Shield and Stats tabs (both owned by the shield/stats area).
 */

/** Section heading: board voice, announced as a heading by TalkBack. More space above than below. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 28.dp, bottom = 4.dp)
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
fun Explainer(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.signals.inkMuted,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp),
    )
}

/** Whole row toggles the switch: one 48dp+ target, read by TalkBack as a switch with its label. */
@Composable
fun SwitchRow(
    title: String,
    body: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    extra: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (body != null) {
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.signals.inkMuted, modifier = Modifier.padding(top = 2.dp))
            }
            extra?.invoke()
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

object ShieldFormat {
    fun count(n: Number): String = NumberFormat.getIntegerInstance().format(n)

    fun relative(ms: Long): String =
        DateUtils.getRelativeTimeSpanString(ms, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

    /** Localised country name from an ISO code, e.g. "DE" -> "Germany". */
    fun country(cc: String): String =
        Locale("", cc).getDisplayCountry(Locale.getDefault()).ifBlank { cc }

    fun percent(part: Int, whole: Int): String =
        if (whole <= 0) "0%" else NumberFormat.getPercentInstance().apply { maximumFractionDigits = if (part * 100 / whole < 1 && part > 0) 1 else 0 }
            .format(part.toDouble() / whole)
}
