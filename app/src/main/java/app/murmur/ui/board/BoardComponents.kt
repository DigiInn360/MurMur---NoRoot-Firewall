@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.murmur.ui.board

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.Animatable
import app.murmur.ui.components.TagKind
import app.murmur.ui.components.tagKind
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.model.CaptureState
import app.murmur.core.model.Connection
import app.murmur.ui.components.BoardRow
import app.murmur.ui.components.Format
import app.murmur.ui.components.MotionTokens
import app.murmur.ui.components.FlipText
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import java.text.NumberFormat

/* ------------------------------------------------------------------ press feedback */

/** Subtle scale-down while pressed (on press, not release). Off when animations are removed. */
@Composable
internal fun Modifier.pressScale(source: InteractionSource, reduced: Boolean): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(
        if (pressed && !reduced) 0.97f else 1f,
        tween(MotionTokens.Press, easing = MotionTokens.EaseOut),
        label = "press",
    )
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/* ------------------------------------------------------------------ demo badge */

@Composable
internal fun DemoBadge(modifier: Modifier = Modifier) {
    val desc = stringResource(R.string.board_demo_badge_desc)
    Box(
        modifier
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .clearAndSetSemantics { contentDescription = desc }
    ) {
        Text(stringResource(R.string.board_demo_badge).uppercase(), style = BoardText.tag, color = MaterialTheme.colorScheme.onSurface)
    }
}

/* ------------------------------------------------------------------ search + filters */

@Composable
internal fun SearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text(stringResource(R.string.board_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.board_search_clear))
                }
            }
        },
        shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.signals.rule,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    )
}

@Composable
internal fun FilterRow(
    filter: BoardFilter,
    onFilter: (BoardFilter) -> Unit,
    group: GroupBy,
    onGroup: (GroupBy) -> Unit,
    protocols: List<String>,
    apps: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusFilter.entries.forEach { sf ->
            val label = stringResource(
                when (sf) {
                    StatusFilter.ALL -> R.string.board_filter_all
                    StatusFilter.LIVE -> R.string.board_filter_live
                    StatusFilter.CANCELLED -> R.string.board_filter_cancelled
                    StatusFilter.THREATS -> R.string.board_filter_threats
                }
            )
            BoardChip(label, selected = filter.status == sf, onClick = { onFilter(filter.copy(status = sf)) })
        }
        BoardChip(stringResource(R.string.board_filter_new), selected = filter.newOnly, onClick = { onFilter(filter.copy(newOnly = !filter.newOnly)) })
        MenuChip(
            label = filter.protocol ?: stringResource(R.string.board_filter_protocol),
            selected = filter.protocol != null,
            options = listOf(null to stringResource(R.string.board_filter_any_protocol)) + protocols.map { it to it },
            onPick = { onFilter(filter.copy(protocol = it)) },
        )
        MenuChip(
            label = filter.app?.let { k -> apps.firstOrNull { it.first == k }?.second } ?: stringResource(R.string.board_filter_app),
            selected = filter.app != null,
            options = listOf(null to stringResource(R.string.board_filter_any_app)) + apps.map { it.first to it.second },
            onPick = { onFilter(filter.copy(app = it)) },
        )
        val groupNames = mapOf(
            GroupBy.TIME to stringResource(R.string.board_group_time),
            GroupBy.APP to stringResource(R.string.board_group_app),
            GroupBy.DOMAIN to stringResource(R.string.board_group_domain),
        )
        MenuChip(
            label = stringResource(R.string.board_group, groupNames.getValue(group)),
            selected = group != GroupBy.TIME,
            options = GroupBy.entries.map { it to groupNames.getValue(it) },
            onPick = { if (it != null) onGroup(it) },
        )
    }
}

@Composable
private fun BoardChip(label: String, selected: Boolean, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        trailingIcon = trailing,
        shape = MaterialTheme.shapes.small,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTrailingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    )
}

@Composable
private fun <T> MenuChip(label: String, selected: Boolean, options: List<Pair<T?, String>>, onPick: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        BoardChip(label, selected, onClick = { open = true }, trailing = {
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
        })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}

/* ------------------------------------------------------------------ section headers */

@Composable
internal fun SectionHeader(section: Section, modifier: Modifier = Modifier) {
    val s = MaterialTheme.signals
    val title = when (section.kind) {
        SectionKind.PINNED -> stringResource(R.string.board_section_pinned)
        else -> section.title ?: stringResource(R.string.board_unknown_app)
    }
    val count = pluralStringResource(R.plurals.board_section_count, section.rows.size, section.rows.size, Format.bytes(section.totalBytes))
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .semantics(mergeDescendants = true) { heading() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (section.kind == SectionKind.APP) AppIcon(section.packageName, 28.dp)
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                FlipText(count, BoardText.figures, color = s.inkMuted)
            }
            HorizontalDivider(color = s.rule)
        }
    }
}

/** Sticky column strip with a solid ground so rows don't show through it. */
@Composable
internal fun StickyBoardHeader(modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = modifier.fillMaxWidth()) {
        Column {
            app.murmur.ui.components.BoardHeader()
            HorizontalDivider(color = MaterialTheme.signals.rule)
        }
    }
}

/* ------------------------------------------------------------------ empty states */

@Composable
internal fun EmptyState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    action: String? = null,
    primary: Boolean = false,
    onAction: () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.signals.inkMuted,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(320.dp),
        )
        if (detail != null) {
            Spacer(Modifier.height(8.dp))
            Text(detail, style = BoardText.data, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            val src = remember { MutableInteractionSource() }
            val reduced = app.murmur.ui.components.reducedMotion()
            if (primary) {
                Button(onClick = onAction, interactionSource = src, modifier = Modifier.heightIn(min = 48.dp).pressScale(src, reduced), shape = MaterialTheme.shapes.small) { Text(action) }
            } else {
                TextButton(onClick = onAction, interactionSource = src, modifier = Modifier.heightIn(min = 48.dp).pressScale(src, reduced)) { Text(action) }
            }
        }
    }
}

/* ------------------------------------------------------------------ paused pill */

@Composable
internal fun PausedPill(newCount: Int, onResume: () -> Unit, modifier: Modifier = Modifier) {
    val desc = stringResource(R.string.board_paused_resume_desc)
    val src = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onResume,
        interactionSource = src,
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(src, app.murmur.ui.components.reducedMotion())
            .semantics { contentDescription = desc },
        shape = MaterialTheme.shapes.small,
    ) {
        Icon(Icons.Outlined.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        FlipText(
            if (newCount > 0) stringResource(R.string.board_paused_new, newCount) else stringResource(R.string.board_paused),
            MaterialTheme.typography.labelLarge,
        )
    }
}

/* ------------------------------------------------------------------ app icon */

@Composable
internal fun AppIcon(packageName: String?, size: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bmp by produceState<ImageBitmap?>(null, packageName, px) {
        value = if (packageName == null) null else withContext(Dispatchers.IO) {
            runCatching { MurmurApp.container.apps.icon(packageName)?.toBitmap(px, px)?.asImageBitmap() }.getOrNull()
        }
    }
    val b = bmp
    if (b != null) {
        Image(b, contentDescription = null, modifier = modifier.size(size))
    } else {
        Box(
            modifier.size(size).background(MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Android, contentDescription = null, tint = MaterialTheme.signals.inkMuted, modifier = Modifier.size(size * 0.6f))
        }
    }
}

/* ------------------------------------------------------------------ swipe-to-block row */

/**
 * A [BoardRow] that blocks in one gesture (Principle 3): swipe right to block (or allow) the
 * app, swipe left to block (or allow) the destination for every app. The row springs back;
 * the caller shows an Undo snackbar. TalkBack gets the same actions as custom actions.
 */
@Composable
internal fun SwipeBoardRow(
    c: Connection,
    pro: Boolean,
    appBlocked: Boolean,
    domainBlocked: Boolean,
    pinned: Boolean,
    onOpen: () -> Unit,
    onToggleApp: () -> Unit,
    onToggleDomain: () -> Unit,
    onTogglePin: () -> Unit,
    modifier: Modifier = Modifier,
    sweep: (() -> Float)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val canApp = c.packageName != null
    val canDomain = c.domain != null
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { it * 0.33f })

    LaunchedEffect(state) {
        snapshotFlow { state.targetValue }.drop(1).collect {
            if (it != SwipeToDismissBoxValue.Settled) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    val toggleApp by rememberUpdatedState(onToggleApp)
    val toggleDomain by rememberUpdatedState(onToggleDomain)
    LaunchedEffect(state.currentValue) {
        when (state.currentValue) {
            SwipeToDismissBoxValue.StartToEnd -> { toggleApp(); state.reset() }
            SwipeToDismissBoxValue.EndToStart -> { toggleDomain(); state.reset() }
            SwipeToDismissBoxValue.Settled -> Unit
        }
    }

    val blockApp = stringResource(if (appBlocked) R.string.board_swipe_allow_app else R.string.board_swipe_block_app)
    val blockDomain = stringResource(if (domainBlocked) R.string.board_swipe_allow_domain else R.string.board_swipe_block_domain)
    val open = stringResource(R.string.board_action_open)
    val pin = stringResource(if (pinned) R.string.board_action_unpin else R.string.board_action_pin)

    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        enableDismissFromStartToEnd = canApp,
        enableDismissFromEndToStart = canDomain,
        backgroundContent = {
            val dir = state.dismissDirection
            val s = MaterialTheme.signals
            val (label, allowing) = when (dir) {
                SwipeToDismissBoxValue.StartToEnd -> blockApp to appBlocked
                SwipeToDismissBoxValue.EndToStart -> blockDomain to domainBlocked
                else -> null to false
            }
            val bg = when {
                label == null -> Color.Transparent
                allowing -> s.go
                else -> s.cancel
            }
            Box(
                Modifier.fillMaxSize().background(bg).padding(horizontal = 24.dp),
                contentAlignment = if (dir == SwipeToDismissBoxValue.EndToStart) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                if (label != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(if (allowing) Icons.Outlined.CheckCircle else Icons.Outlined.Block, contentDescription = null, tint = s.onSignal)
                        Text(label.uppercase(), style = BoardText.tag, color = s.onSignal)
                    }
                }
            }
        },
    ) {
        // A departure that just arrived folds down from its top edge like a flap on the board.
        val reduced = app.murmur.ui.components.reducedMotion()
        val fold = remember(c.id) {
            Animatable(if (!reduced && System.currentTimeMillis() - c.firstSeen < 1_500) 1f else 0f)
        }
        LaunchedEffect(fold) {
            if (fold.value > 0f) fold.animateTo(0f, tween(360, easing = MotionTokens.EaseOut))
        }
        val live = sweep != null && c.tagKind() == TagKind.LIVE
        val go = MaterialTheme.signals.go
        val phase = remember(c.id) { ((c.id % 7 + 7) % 7) / 7f }
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .graphicsLayer {
                    val f = fold.value
                    if (f > 0f) {
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        rotationX = -80f * f
                        alpha = 1f - 0.7f * f
                        cameraDistance = 14f * density
                    }
                }
                .then(
                    if (live) Modifier.drawWithContent {
                        drawContent()
                        drawLiveSweep((sweep!!() + phase) % 1f, go.copy(alpha = 0.85f))
                    } else Modifier
                ),
        ) {
            BoardRow(
                c = c,
                onClick = onOpen,
                pro = pro,
                modifier = Modifier.semantics {
                    customActions = buildList {
                        add(CustomAccessibilityAction(open) { onOpen(); true })
                        if (canApp) add(CustomAccessibilityAction(blockApp) { onToggleApp(); true })
                        if (canDomain) add(CustomAccessibilityAction(blockDomain) { onToggleDomain(); true })
                        add(CustomAccessibilityAction(pin) { onTogglePin(); true })
                    }
                },
            )
        }
    }
}

/** The rule (exact or "*.suffix") in [rules] that covers [domain], if any. */
internal fun matchingDomainRule(rules: Set<String>, domain: String): String? =
    rules.firstOrNull { it == domain } ?: rules.firstOrNull { r ->
        r.startsWith("*.") && r.removePrefix("*.").let { s -> domain == s || domain.endsWith(".$s") }
    }
