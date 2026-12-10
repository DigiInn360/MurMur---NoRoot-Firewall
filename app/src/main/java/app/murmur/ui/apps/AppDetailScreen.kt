package app.murmur.ui.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.sp
import app.murmur.ui.components.DigiInnSignature
import app.murmur.ui.components.SplitFlapDisplay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.apps.PackageAppDirectory
import app.murmur.core.model.AppInfo
import app.murmur.core.model.Connection
import app.murmur.core.rules.AppRule
import app.murmur.core.rules.AppStanding
import app.murmur.core.rules.DomainPatterns
import app.murmur.core.rules.NetworkKind
import app.murmur.core.rules.rulesCovering
import app.murmur.ui.components.BoardHeader
import app.murmur.ui.components.BoardRow
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private data class Destination(
    val label: String,
    val isDomain: Boolean,
    val count: Int,
    val bytes: Long,
    val lastSeen: Long,
)

private const val DEST_PREVIEW = 8
private const val RECENT_LIMIT = 40

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDetailScreen(uid: Int, onBack: () -> Unit, onOpenConnection: (Long) -> Unit) {
    val container = MurmurApp.container
    val dir = container.appDirectoryImpl
    val rules = container.rulesStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    val info by produceState<AppInfo?>(null, uid) {
        value = withContext(Dispatchers.IO) { dir.forUid(uid) ?: PackageAppDirectory.unknown(uid) }
    }
    val connsFlow = remember(uid) {
        container.connections.connections.map { all -> all.filter { it.uid == uid } }.flowOn(Dispatchers.Default)
    }
    val conns by connsFlow.collectAsState(emptyList())
    val sessionFlow = remember { container.connections.connections.map { all -> all.sumOf { it.totalBytes } }.flowOn(Dispatchers.Default) }
    val sessionBytes by sessionFlow.collectAsState(0L)
    val liveNow = rememberNow(10_000)
    val appRules by rules.appRules.collectAsState()
    val blockedDomains by rules.blockedDomains.collectAsState()
    val epoch by rules.epoch.collectAsState()
    val network by rules.network.collectAsState()
    val pro by container.settings.proMode.collectAsState()
    val now = rememberNow()

    val app = info
    Scaffold(
        contentWindowInsets = WindowInsets.navigationBars,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.apps_back))
                    }
                },
                title = {
                    Text(app?.label ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        if (app == null) return@Scaffold
        val pkg = app.packageName
        val rule = appRules[pkg] ?: AppRule.EMPTY
        val standing = remember(rule, epoch, now) { rules.standing(pkg, now) }
        val usage = remember(conns) { usageByUid(conns)[uid] ?: AppUsage() }
        val destinations = remember(conns) { groupDestinations(conns) }
        var showAllDest by rememberSaveable { mutableStateOf(false) }

        fun blockWithUndo(message: String, change: () -> Unit) {
            val snap = rules.snapshot(listOf(pkg))
            change()
            scope.showUndo(snackbar, message, context.getString(R.string.apps_undo)) { rules.restore(snap) }
        }

        LazyColumn(
            Modifier.padding(pad).fillMaxSize().imePadding(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item(key = "header") { Header(app, standing, rule, live = usage.isLive(liveNow)) }
            item(key = "totals") { Totals(usage, sessionBytes) }

            // ---- Access --------------------------------------------------------------------
            item(key = "access") {
                Column {
                    SectionTitle(stringResource(R.string.apps_detail_access))
                    val allowed = standing is AppStanding.Allowed || standing is AppStanding.Conditional
                    val sig = MaterialTheme.signals
                    val goColors = SegmentedButtonDefaults.colors(
                        activeContainerColor = sig.go.copy(alpha = 0.18f),
                        activeContentColor = MaterialTheme.colorScheme.onSurface,
                        activeBorderColor = sig.go,
                    )
                    val cancelColors = SegmentedButtonDefaults.colors(
                        activeContainerColor = sig.cancel.copy(alpha = 0.18f),
                        activeContentColor = MaterialTheme.colorScheme.onSurface,
                        activeBorderColor = sig.cancel,
                    )
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        SegmentedButton(
                            colors = goColors,
                            selected = allowed,
                            onClick = { if (!allowed) rules.setAppBlocked(pkg, false) },
                            shape = SegmentedButtonDefaults.itemShape(0, 2),
                            icon = { SegmentedButtonDefaults.Icon(allowed) { Icon(Icons.Outlined.CheckCircle, null, tint = sig.go) } },
                            label = { Text(stringResource(R.string.apps_state_allowed)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                        SegmentedButton(
                            selected = !allowed,
                            onClick = {
                                if (standing !is AppStanding.Blocked) blockWithUndo(context.getString(R.string.apps_blocked_snack, app.label)) {
                                    rules.setAppBlocked(pkg, true)
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(1, 2),
                            colors = cancelColors,
                            icon = { SegmentedButtonDefaults.Icon(!allowed) { Icon(Icons.Outlined.Block, null, tint = sig.cancel) } },
                            label = { Text(stringResource(R.string.apps_state_blocked)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }
            item(key = "temp") {
                TemporaryBlock(
                    standing = standing,
                    onBlockFor = { ms, label ->
                        blockWithUndo(context.getString(R.string.apps_temp_snack, app.label, Format.time(System.currentTimeMillis() + ms))) {
                            rules.blockFor(pkg, ms)
                        }
                    },
                    onAllowNow = { rules.cancelTemporaryBlock(pkg) },
                    onAllowHeld = { rules.allowThroughLockdown(pkg) },
                )
            }

            // ---- Conditions ----------------------------------------------------------------
            item(key = "conditions") {
                Column {
                    val enabled = standing !is AppStanding.Blocked
                    SectionTitle(stringResource(R.string.apps_detail_conditions))
                    if (!enabled) {
                        Text(
                            stringResource(R.string.apps_detail_cond_disabled),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.signals.inkMuted,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    ConditionChips(
                        rule = rule,
                        enabled = enabled,
                        hint = when (network) {
                            NetworkKind.MOBILE -> stringResource(R.string.apps_detail_now_mobile)
                            NetworkKind.WIFI -> stringResource(R.string.apps_detail_now_wifi)
                            else -> null
                        },
                        onMobile = { rules.setBlockOnMobile(pkg, it) },
                        onWifi = { rules.setBlockOnWifi(pkg, it) },
                        onScreen = { rules.setBlockScreenOff(pkg, it) },
                    )
                }
            }

            // ---- Note ----------------------------------------------------------------------
            item(key = "note") {
                var note by rememberSaveable(pkg) { mutableStateOf(rule.note) }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(500); rules.setNote(pkg, note) },
                    label = { Text(stringResource(R.string.apps_detail_note)) },
                    placeholder = { Text(stringResource(R.string.apps_detail_note_hint)) },
                    minLines = 1,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                )
            }

            // ---- Destinations --------------------------------------------------------------
            if (destinations.isNotEmpty()) {
                item(key = "dest-title") {
                    Column {
                        SectionTitle(stringResource(R.string.apps_detail_destinations))
                        Text(
                            stringResource(R.string.apps_detail_destinations_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.signals.inkMuted,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
                        )
                    }
                }
                val visible = if (showAllDest) destinations else destinations.take(DEST_PREVIEW)
                items(visible, key = { "d:" + it.label }) { d ->
                    val covering = if (d.isDomain) DomainPatterns.rulesCovering(d.label, blockedDomains) else emptyList()
                    DestinationRow(d, usage.bytes, blocked = covering.isNotEmpty(), covering.firstOrNull()) { allow ->
                        if (allow) {
                            rules.removeDomains(covering)
                            scope.showUndo(
                                snackbar,
                                context.getString(R.string.apps_domain_allowed_snack, covering.joinToString()),
                                context.getString(R.string.apps_undo),
                            ) { rules.addDomains(covering) }
                        } else {
                            rules.setDomainBlocked(d.label, true)
                            scope.showUndo(
                                snackbar,
                                context.getString(R.string.apps_domain_blocked_snack, d.label),
                                context.getString(R.string.apps_undo),
                            ) { rules.setDomainBlocked(d.label, false) }
                        }
                    }
                }
                if (!showAllDest && destinations.size > DEST_PREVIEW) {
                    item(key = "dest-more") {
                        TextButton(onClick = { showAllDest = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.apps_detail_show_all, destinations.size))
                        }
                    }
                }
            }

            // ---- Recent connections ----------------------------------------------------------
            recentConnections(conns, pro, onOpenConnection)
            item(key = "signature") {
                DigiInnSignature(Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp))
            }
        }
    }
}

private fun groupDestinations(conns: List<Connection>): List<Destination> =
    conns.groupBy { it.domain?.lowercase() ?: it.dstIp }
        .map { (label, list) ->
            Destination(
                label = label,
                isDomain = list.first().domain != null,
                count = list.size,
                bytes = list.sumOf { it.totalBytes },
                lastSeen = list.maxOf { it.lastSeen },
            )
        }
        .sortedWith(compareByDescending<Destination> { it.bytes }.thenByDescending { it.count })

private fun LazyListScope.recentConnections(conns: List<Connection>, pro: Boolean, onOpen: (Long) -> Unit) {
    item(key = "recent-title") { SectionTitle(stringResource(R.string.apps_detail_recent)) }
    if (conns.isEmpty()) {
        item(key = "recent-empty") {
            Text(
                stringResource(R.string.apps_detail_no_traffic),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.signals.inkMuted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        return
    }
    item(key = "recent-header") { BoardHeader() }
    items(conns.take(RECENT_LIMIT), key = { "c:" + it.id }) { c ->
        BoardRow(c, onClick = { onOpen(c.id) }, pro = pro)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** Lockup-style header: large icon (with live dot), app name in the board voice, package as data. */
@Composable
private fun Header(app: AppInfo, standing: AppStanding, rule: AppRule, live: Boolean) {
    val s = MaterialTheme.signals
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AppIconLive(app.packageName, 72.dp, live = live && standing is AppStanding.Allowed)
            Column(Modifier.weight(1f)) {
                Text(
                    app.label,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    if (app.packageName.startsWith(PackageAppDirectory.SPECIAL_PREFIX)) "uid ${app.uid}" else app.packageName,
                    style = BoardText.data,
                    color = s.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            Modifier.padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RuleTag(standing)
            FlipText(standingText(standing, rule), MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
        }
        if (app.isSystem && (app.packageName.startsWith(PackageAppDirectory.SPECIAL_PREFIX) || app.uid % 100_000 < 10_000)) {
            Text(
                stringResource(R.string.apps_detail_system_warning),
                style = MaterialTheme.typography.bodySmall,
                color = s.inkMuted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/**
 * Board panel: the session total on split-flap tiles beside its label, its share of all
 * session data as a gauge, then four equal figures. The total sits in a labelled row, not as
 * a hero number.
 */
@Composable
private fun Totals(u: AppUsage, sessionBytes: Long) {
    val s = MaterialTheme.signals
    val fs = flapScale()
    val share = sharePercent(u.bytes, sessionBytes)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Column(Modifier.semantics(mergeDescendants = true) { }) {
                Text(stringResource(R.string.apps_detail_total), style = BoardText.tag, color = s.inkMuted, modifier = Modifier.padding(bottom = 6.dp))
                val total = Format.bytes(u.bytes)
                SplitFlapDisplay(total, minChars = 7, tileWidth = 20.dp * fs, tileHeight = 30.dp * fs, fontSize = 21.sp)
            }
            Row(
                Modifier.padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ShareBar(u.bytes.toFloat() / sessionBytes.coerceAtLeast(1), s.go, Modifier.weight(1f).clearAndSetSemantics { })
                Text(stringResource(R.string.apps_detail_share, share), style = MaterialTheme.typography.labelMedium, color = s.inkMuted)
            }
            HorizontalDivider(color = s.rule, modifier = Modifier.padding(top = 14.dp, bottom = 12.dp))
            Row(Modifier.fillMaxWidth()) {
                listOf(
                    R.string.apps_detail_sent to Format.bytes(u.sent),
                    R.string.apps_detail_received to Format.bytes(u.received),
                    R.string.apps_detail_connections to u.count.toString(),
                    R.string.apps_detail_refused to u.refused.toString(),
                ).forEach { (label, value) ->
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                        Text(
                            stringResource(label).uppercase(),
                            style = BoardText.tag,
                            color = s.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        FlipText(
                            value,
                            BoardText.figures,
                            color = if (label == R.string.apps_detail_refused && u.refused > 0) s.cancel else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemporaryBlock(
    standing: AppStanding,
    onBlockFor: (Long, String) -> Unit,
    onAllowNow: () -> Unit,
    onAllowHeld: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp)) {
        when (standing) {
            is AppStanding.BlockedUntil -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Timer, null, tint = MaterialTheme.signals.inkMuted)
                Text(
                    stringResource(R.string.apps_state_blocked_until, Format.time(standing.until)),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
                TextButton(onClick = onAllowNow) { Text(stringResource(R.string.apps_detail_allow_now)) }
            }
            AppStanding.HeldByLockdown -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.apps_detail_held_body), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onAllowHeld, shape = MaterialTheme.shapes.small) {
                    Text(stringResource(R.string.apps_detail_allow))
                }
            }
            AppStanding.Blocked -> Unit
            else -> {
                Text(
                    stringResource(R.string.apps_detail_block_for),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val sig = MaterialTheme.signals
                    listOf(
                        R.string.apps_detail_15m to 15 * 60_000L,
                        R.string.apps_detail_1h to 60 * 60_000L,
                        R.string.apps_detail_8h to 8 * 60 * 60_000L,
                    ).forEach { (res, ms) ->
                        val label = stringResource(res)
                        val cd = stringResource(R.string.apps_detail_block_for_cd, label)
                        AssistChip(
                            onClick = { onBlockFor(ms, label) },
                            label = { Text(label) },
                            leadingIcon = { Icon(Icons.Outlined.Timer, null, tint = sig.cancel, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                            modifier = Modifier.semantics { contentDescription = cd },
                        )
                    }
                }
            }
        }
    }
}

/** "Only block when": three multi-select chips; a selected chip is a block condition (brand red). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionChips(
    rule: AppRule,
    enabled: Boolean,
    hint: String?,
    onMobile: (Boolean) -> Unit,
    onWifi: (Boolean) -> Unit,
    onScreen: (Boolean) -> Unit,
) {
    val sig = MaterialTheme.signals
    val colors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = sig.cancel.copy(alpha = 0.16f),
        selectedLabelColor = MaterialTheme.colorScheme.onSurface,
        selectedLeadingIconColor = sig.cancel,
    )
    Column(Modifier.padding(horizontal = 16.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple(R.string.apps_detail_cond_mobile, rule.blockOnMobile, onMobile),
                Triple(R.string.apps_detail_cond_wifi, rule.blockOnWifi, onWifi),
                Triple(R.string.apps_detail_cond_screen, rule.blockScreenOff, onScreen),
            ).forEach { (res, on, change) ->
                FilterChip(
                    selected = on,
                    onClick = { change(!on) },
                    enabled = enabled,
                    label = { Text(stringResource(res)) },
                    leadingIcon = if (on) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
                    colors = colors,
                )
            }
        }
        Text(
            listOfNotNull(hint, stringResource(R.string.apps_detail_cond_screen_body)).joinToString(" "),
            style = MaterialTheme.typography.bodySmall,
            color = sig.inkMuted,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun DestinationRow(d: Destination, appBytes: Long, blocked: Boolean, coveringRule: String?, onAllow: (Boolean) -> Unit) {
    val s = MaterialTheme.signals
    Column(if (blocked) Modifier.background(s.cancel.copy(alpha = 0.07f)) else Modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    d.label,
                    style = if (d.isDomain) BoardText.destination else BoardText.data,
                    color = if (blocked) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f) else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (blocked) RuleTag(AppStanding.Blocked)
                    Text(
                        pluralStringResource(R.plurals.apps_usage, d.count, Format.bytes(d.bytes), d.count) +
                            if (coveringRule != null && coveringRule != d.label) " · $coveringRule" else "",
                        style = BoardText.figures,
                        color = s.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (d.bytes > 0) {
                    ShareBar(
                        d.bytes.toFloat() / appBytes.coerceAtLeast(1),
                        if (blocked) s.inkMuted else s.go,
                        Modifier.fillMaxWidth().padding(top = 6.dp, end = 8.dp).clearAndSetSemantics { },
                    )
                }
            }
            if (d.isDomain) {
                AccessSwitch(
                    allowed = !blocked,
                    onChange = onAllow,
                    label = stringResource(R.string.apps_detail_dest_access, d.label),
                )
            }
        }
        HorizontalDivider(color = s.rule, modifier = Modifier.padding(start = 16.dp))
    }
}
