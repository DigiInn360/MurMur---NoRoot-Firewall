package app.murmur.ui.apps

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.apps.PackageAppDirectory
import app.murmur.core.model.Connection
import app.murmur.core.rules.AppRule
import app.murmur.core.rules.AppStanding
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Per-app traffic this session, derived from the connection store. */
data class AppUsage(
    val bytes: Long = 0,
    val sent: Long = 0,
    val received: Long = 0,
    val count: Int = 0,
    val refused: Int = 0,
    val lastSeen: Long = 0,
)

fun usageByUid(list: List<Connection>): Map<Int, AppUsage> {
    val out = HashMap<Int, AppUsage>()
    for (c in list) {
        val u = out[c.uid] ?: AppUsage()
        out[c.uid] = u.copy(
            bytes = u.bytes + c.totalBytes,
            sent = u.sent + c.bytesSent,
            received = u.received + c.bytesRecv,
            count = u.count + 1,
            refused = u.refused + if (c.blockReason != null) 1 else 0,
            lastSeen = maxOf(u.lastSeen, c.lastSeen),
        )
    }
    return out
}

/** Wall clock that ticks so countdowns ("blocked until") stay honest on screen. */
@Composable
fun rememberNow(periodMs: Long = 30_000): Long {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) {
            delay(periodMs)
            now.longValue = System.currentTimeMillis()
        }
    }
    return now.longValue
}

/** App icon from the directory's cache, loaded off the main thread; generic glyph otherwise. */
@Composable
fun AppIcon(packageName: String, size: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap by produceState<ImageBitmap?>(null, packageName, px) {
        value = withContext(Dispatchers.IO) {
            runCatching { MurmurApp.container.apps.icon(packageName)?.toBitmap(px, px)?.asImageBitmap() }.getOrNull()
        }
    }
    val b = bitmap
    if (b != null) {
        Image(b, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(
            modifier
                .size(size)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (packageName.startsWith(PackageAppDirectory.SPECIAL_PREFIX)) Icons.Outlined.Memory else Icons.Outlined.Android,
                contentDescription = null,
                tint = MaterialTheme.signals.inkMuted,
                modifier = Modifier.size(size * 0.6f),
            )
        }
    }
}

/** Tag word for a standing. Always a word; colour only reinforces it. */
@Composable
fun RuleTag(standing: AppStanding, modifier: Modifier = Modifier) {
    val s = MaterialTheme.signals
    val (word, fg, bg) = when (standing) {
        AppStanding.Allowed -> Triple(stringResource(R.string.apps_tag_allowed), s.go, Color.Transparent)
        is AppStanding.Conditional ->
            if (standing.activeNow) Triple("CANCELLED", s.onSignal, s.cancel)
            else Triple(stringResource(R.string.apps_tag_limited), s.inkMuted, Color.Transparent)
        AppStanding.Blocked, is AppStanding.BlockedUntil -> Triple("CANCELLED", s.onSignal, s.cancel)
        AppStanding.HeldByLockdown -> Triple(stringResource(R.string.apps_tag_held), s.onSignal, s.cancel)
    }
    Box(
        modifier
            .background(bg, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = if (bg == Color.Transparent) 0.dp else 6.dp, vertical = 2.dp),
    ) {
        FlipText(word, BoardText.tag, color = fg)
    }
}

/** Plain-language line for a standing, e.g. "Blocked until 15:40" or "Blocked on mobile data". */
@Composable
fun standingText(standing: AppStanding, rule: AppRule): String = when (standing) {
    AppStanding.Allowed -> stringResource(R.string.apps_state_allowed)
    AppStanding.Blocked -> stringResource(R.string.apps_state_blocked)
    is AppStanding.BlockedUntil -> stringResource(R.string.apps_state_blocked_until, Format.time(standing.until))
    AppStanding.HeldByLockdown -> stringResource(R.string.apps_state_held)
    is AppStanding.Conditional -> {
        val parts = buildList {
            if (rule.blockOnMobile) add(stringResource(R.string.apps_cond_mobile))
            if (rule.blockOnWifi) add(stringResource(R.string.apps_cond_wifi))
            if (rule.blockScreenOff) add(stringResource(R.string.apps_cond_screen))
        }
        stringResource(R.string.apps_cond_summary, parts.joinToString(", "))
    }
}

/** Switch where ON = internet allowed. Thumb carries a check or cross so state isn't colour-only. */
@Composable
fun AccessSwitch(allowed: Boolean, onChange: (Boolean) -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val s = MaterialTheme.signals
    val stateWord = stringResource(if (allowed) R.string.apps_state_allowed else R.string.apps_state_blocked)
    Switch(
        checked = allowed,
        onCheckedChange = onChange,
        enabled = enabled,
        modifier = modifier.semantics {
            contentDescription = label
            stateDescription = stateWord
        },
        thumbContent = {
            Icon(
                if (allowed) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
        colors = SwitchDefaults.colors(
            checkedTrackColor = s.go,
            checkedThumbColor = s.onSignal,
            checkedIconColor = s.go,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            uncheckedBorderColor = s.cancel,
            uncheckedThumbColor = s.cancel,
            uncheckedIconColor = s.onSignal,
        ),
    )
}

/** An app counts as "live" when it moved data in the last minute. */
const val LIVE_WINDOW_MS = 60_000L

fun AppUsage?.isLive(now: Long): Boolean = this != null && count > 0 && now - lastSeen < LIVE_WINDOW_MS

/** Split-flap tiles grow with the font scale (to 1.3x) so headline figures stay legible. */
@Composable
internal fun flapScale(): Float = LocalDensity.current.fontScale.coerceIn(1f, 1.3f)

/** App icon with an optional live dot (go green, ringed in the ground colour) at its corner. */
@Composable
fun AppIconLive(packageName: String, size: Dp, live: Boolean, modifier: Modifier = Modifier) {
    val liveWord = stringResource(R.string.apps_live_cd)
    Box(modifier.size(size)) {
        AppIcon(packageName, size)
        if (live) {
            val dot = (size * 0.28f).coerceAtLeast(10.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(dot)
                    .background(MaterialTheme.colorScheme.background, CircleShape)
                    .padding(2.dp)
                    .background(MaterialTheme.signals.go, CircleShape)
                    .semantics { contentDescription = liveWord },
            )
        }
    }
}

/**
 * Thin board gauge: this item's share of a whole (session data). Track is the rule colour,
 * fill carries the item's meaning (go for allowed traffic, muted for cancelled). Never below
 * a visible sliver when the share is non-zero.
 */
@Composable
fun ShareBar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val f = if (fraction <= 0f) 0f else fraction.coerceIn(0.02f, 1f)
    Box(
        modifier
            .height(4.dp)
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.signals.rule),
    ) {
        if (f > 0f) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(f)
                    .background(color, MaterialTheme.shapes.extraSmall),
            )
        }
    }
}

fun sharePercent(part: Long, whole: Long): String = when {
    whole <= 0 || part <= 0 -> "0%"
    part * 100 < whole -> "<1%"
    else -> "${(part * 100 / whole)}%"
}
