package app.murmur.ui.apps

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.sp
import app.murmur.ui.components.DigiInnMark
import app.murmur.ui.components.DigiInnSignature
import app.murmur.ui.components.SplitFlapDisplay
import app.murmur.ui.theme.Brand
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PublicOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.apps.PackageAppDirectory
import app.murmur.core.model.AppInfo
import app.murmur.core.rules.AppRule
import app.murmur.core.rules.AppStanding
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private enum class AppSort { DATA, NAME, RECENT }
private enum class AppsPage { LIST, DOMAINS }

private data class AppRow(
    val info: AppInfo,
    val usage: AppUsage?,
    val rule: AppRule,
    val standing: AppStanding,
) {
    val key: String get() = info.packageName
    val allowed: Boolean get() = standing is AppStanding.Allowed || (standing is AppStanding.Conditional)
}

/** "Apps" tab: per-app firewall. Blocked domains live one level down, reached from the top bar. */
@Composable
fun AppsScreen(onOpenApp: (Int) -> Unit) {
    var page by rememberSaveable { mutableStateOf(AppsPage.LIST) }
    when (page) {
        AppsPage.LIST -> AppsList(onOpenApp = onOpenApp, onOpenDomains = { page = AppsPage.DOMAINS })
        AppsPage.DOMAINS -> {
            BackHandler { page = AppsPage.LIST }
            BlockedDomainsScreen(onBack = { page = AppsPage.LIST })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun AppsList(onOpenApp: (Int) -> Unit, onOpenDomains: () -> Unit) {
    val container = MurmurApp.container
    val dir = container.appDirectoryImpl
    val rules = container.rulesStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    val version by dir.version.collectAsState()
    val installed by produceState<List<AppInfo>?>(null, version) { value = dir.installed() }
    val usageFlow = remember {
        container.connections.connections.map { usageByUid(it) }.flowOn(Dispatchers.Default)
    }
    val usage by usageFlow.collectAsState(emptyMap())
    val appRules by rules.appRules.collectAsState()
    val epoch by rules.epoch.collectAsState()
    val lockdown by rules.lockdown.collectAsState()
    val now = rememberNow()
    val orderTick = rememberNow(15_000)

    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(AppSort.DATA) }
    var blockedOnly by rememberSaveable { mutableStateOf(false) }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(listOf<String>()) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    val selecting = selection.isNotEmpty()
    BackHandler(enabled = selecting) { selection = emptyList() }

    // Every app we know: installed INTERNET apps plus any uid that showed up in traffic.
    val all: List<AppRow> = remember(installed, usage, appRules, epoch, now) {
        val base = installed ?: return@remember emptyList()
        val seen = base.mapTo(HashSet()) { it.uid }
        val extra = usage.keys.filter { it !in seen }.map { uid -> dir.forUid(uid) ?: PackageAppDirectory.unknown(uid) }
        (base + extra).distinctBy { it.packageName }.map { info ->
            AppRow(info, usage[info.uid], appRules[info.packageName] ?: AppRule.EMPTY, rules.standing(info.packageName, now))
        }
    }

    // Order refreshes on its own every 15 s at most, so rows don't jump under a finger.
    val orderKeys: List<String> = remember(all.size, installed, query, sort, blockedOnly, showSystem, orderTick, appRules) {
        val q = query.trim()
        all.asSequence()
            .filter { showSystem || !it.info.isSystem }
            .filter { !blockedOnly || it.isRefused() }
            .filter { q.isEmpty() || it.info.label.contains(q, ignoreCase = true) || it.info.packageName.contains(q, ignoreCase = true) }
            .sortedWith(
                when (sort) {
                    AppSort.DATA -> compareByDescending<AppRow> { it.usage?.bytes ?: -1L }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.info.label }
                    AppSort.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.info.label }
                    AppSort.RECENT -> compareByDescending<AppRow> { it.usage?.lastSeen ?: 0L }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.info.label }
                }
            )
            .map { it.key }
            .toList()
    }
    val byKey = remember(all) { all.associateBy { it.key } }
    val shown = orderKeys.mapNotNull { byKey[it] }
    val heldCount = remember(all) { all.count { it.standing is AppStanding.HeldByLockdown } }
    val liveNow = rememberNow(10_000)
    val board = remember(all, showSystem, liveNow) {
        val inView = all.filter { showSystem || !it.info.isSystem }
        FirewallBoard(
            allowed = inView.count { !it.isRefused() },
            cancelled = inView.count { it.isRefused() },
            live = inView.count { !it.isRefused() && it.usage.isLive(liveNow) },
            bytes = all.sumOf { it.usage?.bytes ?: 0L },
        )
    }

    fun setAccess(row: AppRow, allowed: Boolean) {
        val snap = rules.snapshot(listOf(row.key))
        rules.setAppBlocked(row.key, !allowed)
        if (!allowed) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.showUndo(snackbar, context.getString(R.string.apps_blocked_snack, row.info.label), context.getString(R.string.apps_undo)) {
                rules.restore(snap)
            }
        }
    }

    fun bulk(blocked: Boolean) {
        val pkgs = selection
        val snap = rules.snapshot(pkgs)
        rules.setAppsBlocked(pkgs, blocked)
        selection = emptyList()
        val msg = context.resources.getQuantityString(
            if (blocked) R.plurals.apps_bulk_blocked_snack else R.plurals.apps_bulk_allowed_snack, pkgs.size, pkgs.size,
        )
        scope.showUndo(snackbar, msg, context.getString(R.string.apps_undo)) { rules.restore(snap) }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (selecting) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { selection = emptyList() }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.apps_selection_close))
                        }
                    },
                    title = { FlipText(pluralStringResource(R.plurals.apps_selected, selection.size, selection.size), MaterialTheme.typography.titleLarge) },
                    actions = {
                        IconButton(onClick = { selection = shown.map { it.key } }) {
                            Icon(Icons.Outlined.DoneAll, stringResource(R.string.apps_select_all))
                        }
                        IconButton(onClick = { bulk(blocked = true) }) {
                            Icon(Icons.Outlined.Block, stringResource(R.string.apps_bulk_block))
                        }
                        IconButton(onClick = { bulk(blocked = false) }) {
                            Icon(Icons.Outlined.CheckCircle, stringResource(R.string.apps_bulk_allow))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.apps_title)) },
                    actions = {
                        IconButton(onClick = onOpenDomains) {
                            Icon(Icons.Outlined.PublicOff, stringResource(R.string.apps_blocked_domains_action))
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Outlined.MoreVert, stringResource(R.string.apps_more_action))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.apps_export_rules)) },
                                    onClick = {
                                        menu = false
                                        val send = Intent(Intent.ACTION_SEND)
                                            .setType("text/plain")
                                            .putExtra(Intent.EXTRA_SUBJECT, "murmur-rules.json")
                                            .putExtra(Intent.EXTRA_TEXT, rules.exportRules())
                                        context.startActivity(Intent.createChooser(send, context.getString(R.string.apps_export_chooser)))
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.apps_import_rules)) },
                                    onClick = { menu = false; showImport = true },
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        },
    ) { pad ->
        if (installed == null) {
            Column(Modifier.padding(pad).fillMaxSize()) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
                Text(
                    stringResource(R.string.apps_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.signals.inkMuted,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            return@Scaffold
        }
        val reduced = reducedMotion()
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "board") { FirewallPanel(board) }
            item(key = "lockdown") {
                LockdownCard(
                    on = lockdown,
                    heldCount = heldCount,
                    onChange = { enabled ->
                        rules.setLockdown(enabled)
                        scope.showUndo(
                            snackbar,
                            context.getString(if (enabled) R.string.apps_lockdown_on_snack else R.string.apps_lockdown_off_snack),
                            context.getString(R.string.apps_undo),
                        ) { rules.setLockdown(!enabled) }
                    },
                )
            }
            stickyHeader(key = "search") {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(top = 8.dp, bottom = 4.dp)) {
                    SearchField(query) { query = it }
                    FilterRow(
                        sort = sort, onSort = { sort = it },
                        blockedOnly = blockedOnly, onBlockedOnly = { blockedOnly = it },
                        showSystem = showSystem, onShowSystem = { showSystem = it },
                    )
                    HorizontalDivider(color = MaterialTheme.signals.rule, modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Text(
                        when {
                            query.isNotBlank() -> stringResource(R.string.apps_empty_search, query.trim())
                            blockedOnly -> stringResource(R.string.apps_empty_blocked)
                            else -> stringResource(R.string.apps_empty)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.signals.inkMuted,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(shown, key = { it.key }) { row ->
                val isSelected = row.key in selection
                AppListRow(
                    row = row,
                    sessionBytes = board.bytes,
                    live = row.usage.isLive(liveNow),
                    selecting = selecting,
                    selected = isSelected,
                    onClick = {
                        if (selecting) selection = if (isSelected) selection - row.key else selection + row.key
                        else onOpenApp(row.info.uid)
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        selection = if (isSelected) selection - row.key else selection + row.key
                    },
                    onAccess = { setAccess(row, it) },
                    modifier = Modifier.animateItem(
                        fadeInSpec = null,
                        fadeOutSpec = null,
                        placementSpec = if (reduced) null else tween(300, easing = app.murmur.ui.components.MotionTokens.EaseInOut),
                    ),
                )
            }
            if (!selecting && shown.size > 1) {
                item(key = "hint") {
                    Text(
                        stringResource(R.string.apps_select_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.signals.inkMuted,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            item(key = "signature") {
                DigiInnSignature(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp))
            }
        }
    }

    if (showImport) {
        ImportRulesDialog(
            onDismiss = { showImport = false },
            onImport = { text ->
                val n = rules.importRules(text)
                if (n != null) {
                    showImport = false
                    scope.launch { snackbar.showSnackbar(context.resources.getQuantityString(R.plurals.apps_import_done, n, n)) }
                }
                n != null
            },
        )
    }
}

private fun AppRow.isRefused(): Boolean = when (standing) {
    AppStanding.Allowed -> false
    is AppStanding.Conditional -> standing.activeNow
    else -> true
}

/** Show a snackbar with Undo; replaces any visible one so Undo always targets the latest action. */
internal fun CoroutineScope.showUndo(host: SnackbarHostState, message: String, undo: String, onUndo: () -> Unit) {
    launch {
        host.currentSnackbarData?.dismiss()
        val r = host.showSnackbar(message, actionLabel = undo, withDismissAction = true, duration = SnackbarDuration.Long)
        if (r == SnackbarResult.ActionPerformed) onUndo()
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.apps_search_hint)) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.apps_search_clear))
                }
            }
        },
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun FilterRow(
    sort: AppSort, onSort: (AppSort) -> Unit,
    blockedOnly: Boolean, onBlockedOnly: (Boolean) -> Unit,
    showSystem: Boolean, onShowSystem: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var open by remember { mutableStateOf(false) }
        val label = sortLabel(sort)
        val selectedWord = stringResource(R.string.apps_selected_state)
        Box {
            AssistChip(
                onClick = { open = true },
                label = { Text(stringResource(R.string.apps_sort_label, label)) },
                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
            )
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                AppSort.entries.forEach { s ->
                    DropdownMenuItem(
                        text = { Text(sortLabel(s)) },
                        leadingIcon = { if (s == sort) Icon(Icons.Filled.Check, contentDescription = null) else Spacer(Modifier.size(24.dp)) },
                        onClick = { onSort(s); open = false },
                        modifier = Modifier.semantics { if (s == sort) stateDescription = selectedWord },
                    )
                }
            }
        }
        FilterChip(
            selected = blockedOnly,
            onClick = { onBlockedOnly(!blockedOnly) },
            label = { Text(stringResource(R.string.apps_filter_blocked)) },
            leadingIcon = if (blockedOnly) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
        )
        FilterChip(
            selected = showSystem,
            onClick = { onShowSystem(!showSystem) },
            label = { Text(stringResource(R.string.apps_filter_system)) },
            leadingIcon = if (showSystem) { { Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) } } else null,
        )
    }
}

@Composable
private fun sortLabel(s: AppSort) = stringResource(
    when (s) {
        AppSort.DATA -> R.string.apps_sort_data
        AppSort.NAME -> R.string.apps_sort_name
        AppSort.RECENT -> R.string.apps_sort_recent
    }
)

private data class FirewallBoard(val allowed: Int, val cancelled: Int, val live: Int, val bytes: Long)

/**
 * The firewall as a departure board: ALLOWED and CANCELLED as split-flap counters
 * (cancelled in DigiInn360 red, the protection colour), plus a split gauge of the two.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FirewallPanel(b: FirewallBoard) {
    val s = MaterialTheme.signals
    val fs = flapScale()
    val width = maxOf(2, b.allowed.toString().length, b.cancelled.toString().length)
    val total = (b.allowed + b.cancelled).coerceAtLeast(1)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.apps_board_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                DigiInnMark(24.dp)
            }
            Spacer(Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.semantics(mergeDescendants = true) { }) {
                    Text(stringResource(R.string.apps_tag_allowed), style = BoardText.tag, color = s.go, modifier = Modifier.padding(bottom = 6.dp))
                    SplitFlapDisplay(
                        b.allowed.toString(), minChars = width,
                        tileWidth = 24.dp * fs, tileHeight = 36.dp * fs, fontSize = 26.sp,
                    )
                }
                Column(Modifier.semantics(mergeDescendants = true) { }) {
                    Text(stringResource(R.string.apps_tag_cancelled), style = BoardText.tag, color = s.cancel, modifier = Modifier.padding(bottom = 6.dp))
                    SplitFlapDisplay(
                        b.cancelled.toString(), minChars = width,
                        tileWidth = 24.dp * fs, tileHeight = 36.dp * fs, fontSize = 26.sp,
                        accentIndex = (0 until width).toSet(), accent = Brand.RedLift,
                    )
                }
            }
            // Split gauge: allowed share in go green, cancelled share in brand red.
            Row(
                Modifier.fillMaxWidth().padding(top = 16.dp).height(6.dp).clearAndSetSemantics { },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (b.allowed > 0) Box(Modifier.weight(b.allowed.toFloat() / total).fillMaxHeight().background(s.go, MaterialTheme.shapes.extraSmall))
                if (b.cancelled > 0) Box(Modifier.weight(b.cancelled.toFloat() / total).fillMaxHeight().background(s.cancel, MaterialTheme.shapes.extraSmall))
                if (b.allowed + b.cancelled == 0) Box(Modifier.weight(1f).fillMaxHeight().background(s.rule, MaterialTheme.shapes.extraSmall))
            }
            FlipText(
                if (b.bytes == 0L) stringResource(R.string.apps_board_quiet)
                else pluralStringResource(R.plurals.apps_board_live, b.live, b.live, Format.bytes(b.bytes)),
                MaterialTheme.typography.bodyMedium,
                color = s.inkMuted,
                maxLines = 2,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

/**
 * Lockdown, said honestly: what it holds (new installs), what it leaves alone (apps already
 * here), and that it only acts while monitoring runs. Brand red border when on: it is protection.
 */
@Composable
private fun LockdownCard(on: Boolean, heldCount: Int, onChange: (Boolean) -> Unit) {
    val s = MaterialTheme.signals
    Surface(
        color = if (on) s.cancel.copy(alpha = 0.08f).compositeOver(MaterialTheme.colorScheme.surfaceContainerLow) else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, if (on) s.cancel.copy(alpha = 0.7f) else s.rule),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier
                .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                if (on) Icons.Outlined.Lock else Icons.Outlined.LockOpen,
                contentDescription = null,
                tint = if (on) s.cancel else s.inkMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.apps_lockdown_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    FlipText(
                        stringResource(if (on) R.string.apps_word_on else R.string.apps_word_off),
                        BoardText.tag,
                        color = if (on) s.cancel else s.inkMuted,
                    )
                }
                Text(
                    stringResource(if (on) R.string.apps_lockdown_on_body else R.string.apps_lockdown_off_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (on && heldCount > 0) {
                    Text(
                        pluralStringResource(R.plurals.apps_lockdown_waiting, heldCount, heldCount),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    stringResource(R.string.apps_lockdown_honest),
                    style = MaterialTheme.typography.bodySmall,
                    color = s.inkMuted,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Switch(checked = on, onCheckedChange = null)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppListRow(
    row: AppRow,
    sessionBytes: Long,
    live: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAccess: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = MaterialTheme.signals
    val refused = row.isRefused()
    val selectedWord = stringResource(if (selected) R.string.apps_selected_state else R.string.apps_not_selected_state)
    val u = row.usage
    val bytes = u?.bytes ?: 0L
    val share = sharePercent(bytes, sessionBytes)
    val shareCd = stringResource(R.string.apps_share_cd, share)
    Column(
        modifier
            .fillMaxWidth()
            // Cancelled apps sit on a faint DigiInn360-red wash, so the list reads at a glance.
            .background(if (refused) s.cancel.copy(alpha = 0.07f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { if (selecting) stateDescription = selectedWord }
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (selecting) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Checkbox(checked = selected, onCheckedChange = null)
                }
            } else {
                AppIconLive(row.info.packageName, 40.dp, live = live && !refused)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    row.info.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (refused) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f) else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    Modifier.padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RuleTag(row.standing)
                    FlipText(
                        if (u == null || u.count == 0) stringResource(R.string.apps_no_traffic)
                        else pluralStringResource(R.plurals.apps_usage, u.count, Format.bytes(u.bytes), u.count),
                        BoardText.figures,
                        color = s.inkMuted,
                    )
                }
                if (bytes > 0) {
                    Row(
                        Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) { contentDescription = shareCd },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ShareBar(
                            fraction = bytes.toFloat() / sessionBytes.coerceAtLeast(1),
                            color = if (refused) s.inkMuted else s.go,
                            modifier = Modifier.weight(1f),
                        )
                        Text(share, style = MaterialTheme.typography.labelSmall, color = s.inkMuted, modifier = Modifier.clearAndSetSemantics { })
                    }
                }
                if (row.standing !is AppStanding.Allowed && row.standing !is AppStanding.Blocked) {
                    Text(
                        standingText(row.standing, row.rule),
                        style = MaterialTheme.typography.bodySmall,
                        color = s.inkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (!selecting) {
                AccessSwitch(
                    allowed = row.allowed,
                    onChange = onAccess,
                    label = stringResource(R.string.apps_access_for, row.info.label),
                    modifier = Modifier.padding(start = 4.dp),
                )
            } else {
                Spacer(Modifier.width(8.dp))
            }
        }
        HorizontalDivider(color = s.rule, modifier = Modifier.padding(start = 72.dp))
    }
}

@Composable
private fun ImportRulesDialog(onDismiss: () -> Unit, onImport: (String) -> Boolean) {
    var text by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.apps_import_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.apps_import_body), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; bad = false },
                    label = { Text(stringResource(R.string.apps_import_field)) },
                    minLines = 4,
                    maxLines = 8,
                    isError = bad,
                    supportingText = if (bad) { { Text(stringResource(R.string.apps_import_bad)) } } else null,
                    textStyle = BoardText.data,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { clipboard.getText()?.text?.let { text = it; bad = false } }) {
                    Text(stringResource(R.string.apps_paste))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { bad = !onImport(text) }) {
                Text(stringResource(R.string.apps_import_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.apps_cancel)) } },
    )
}
