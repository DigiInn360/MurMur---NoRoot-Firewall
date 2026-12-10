@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package app.murmur.ui.board

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.murmur.BuildConfig
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.model.CapturePhase
import app.murmur.core.model.CaptureState
import app.murmur.core.model.Connection
import app.murmur.ui.components.MurmurLockup
import app.murmur.core.model.ConnStatus
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import app.murmur.ui.components.MotionTokens
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.nav.LocalCaptureActions
import app.murmur.ui.theme.signals
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun BoardScreen(onOpenConnection: (Long) -> Unit, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val res = ctx.resources
    val (store, demo) = rememberBoardStore()
    val live by store.connections.collectAsStateWithLifecycle()
    val capture by store.state.collectAsStateWithLifecycle()
    val pro by MurmurApp.container.settings.proMode.collectAsStateWithLifecycle()
    val pins by PinStore.pins.collectAsStateWithLifecycle()
    val rules = if (demo) DemoFeed.rules else MurmurApp.container.rules
    val blockedApps by rules.blockedApps.collectAsStateWithLifecycle()
    val blockedDomains by rules.blockedDomains.collectAsStateWithLifecycle()
    val captureActions = LocalCaptureActions.current
    val reduced = reducedMotion()

    // Filters survive rotation and tab switches.
    var query by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var protocol by rememberSaveable { mutableStateOf<String?>(null) }
    var app by rememberSaveable { mutableStateOf<String?>(null) }
    var newOnly by rememberSaveable { mutableStateOf(false) }
    var group by rememberSaveable { mutableStateOf(GroupBy.TIME) }
    val filter = BoardFilter(query, status, protocol, app, newOnly)
    fun setFilter(f: BoardFilter) { query = f.query; status = f.status; protocol = f.protocol; app = f.app; newOnly = f.newOnly }

    // Pause: freeze the list so it can be read while traffic keeps arriving.
    var frozen by remember { mutableStateOf<List<Connection>?>(null) }
    val shown = frozen ?: live
    val newWhilePaused = remember(frozen, live) {
        val f = frozen ?: return@remember 0
        val ids = f.mapTo(HashSet()) { it.id }
        live.takeWhile { it.id !in ids }.size
    }

    val sections = remember(shown, filter, group, pins) { buildSections(shown, filter, group, pins) }
    val protocols = remember(shown) { protocolOptions(shown) }
    val apps = remember(shown) { appOptions(shown) }

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    fun undoable(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(message, actionLabel = res.getString(R.string.board_undo), withDismissAction = true, duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) undo()
        }
    }

    fun toggleApp(c: Connection) {
        val pkg = c.packageName ?: return
        val r = BoardSource.rulesFor(c)
        val block = !r.isAppBlocked(pkg)
        r.setAppBlocked(pkg, block)
        val name = c.appLabel ?: pkg
        undoable(res.getString(if (block) R.string.board_snack_app_blocked else R.string.board_snack_app_allowed, name)) {
            r.setAppBlocked(pkg, !block)
        }
    }

    fun toggleDomain(c: Connection) {
        val d = c.domain ?: return
        val r = BoardSource.rulesFor(c)
        val existing = matchingDomainRule(r.blockedDomains.value, d)
        if (existing != null) {
            r.setDomainBlocked(existing, false)
            undoable(res.getString(R.string.board_snack_domain_allowed, existing)) { r.setDomainBlocked(existing, true) }
        } else {
            r.setDomainBlocked(d, true)
            undoable(res.getString(R.string.board_snack_domain_blocked, d)) { r.setDomainBlocked(d, false) }
        }
    }

    val running = capture.phase == CapturePhase.RUNNING || capture.phase == CapturePhase.STARTING
    val liveCount = remember(live) { live.count { it.status == ConnStatus.ACTIVE } }
    // One shared clock for every LIVE row's activity sweep; read only in the draw phase.
    val sweepT = rememberInfiniteTransition(label = "sweep")
    val sweepP = sweepT.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "sweepP")
    val sweep: (() -> Float)? = if (reduced) null else ({ sweepP.value })
    val hasData = live.isNotEmpty()
    val showFab = hasData || capture.phase != CapturePhase.STOPPED && capture.phase != CapturePhase.ERROR
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex < 3 } }

    fun startStop() {
        if (demo) { DemoFeed.toggleRunning(); return }
        when (capture.phase) {
            CapturePhase.RUNNING -> captureActions.stop()
            CapturePhase.STOPPED, CapturePhase.ERROR -> captureActions.start()
            else -> Unit // transition in progress: ignore repeat taps
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        // The outer scaffold's navigation bar already consumes the bottom inset.
        contentWindowInsets = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
        topBar = {
            TopAppBar(
                scrollBehavior = scroll,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MurmurLockup(markSize = 30.dp)
                        if (demo) DemoBadge()
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.board_settings))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.board_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(if (frozen != null) R.string.board_menu_resume else R.string.board_menu_pause)) },
                                leadingIcon = { Icon(if (frozen != null) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, null) },
                                enabled = hasData,
                                onClick = {
                                    menuOpen = false
                                    frozen = if (frozen != null) null else live
                                    if (frozen == null) scope.launch { listState.scrollToItem(0) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.board_menu_clear)) },
                                leadingIcon = { Icon(Icons.Outlined.ClearAll, null) },
                                enabled = hasData,
                                onClick = { menuOpen = false; confirmClear = true },
                            )
                            if (BuildConfig.DEBUG) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (demo) R.string.board_menu_demo_off else R.string.board_menu_demo_on)) },
                                    leadingIcon = { Icon(Icons.Outlined.Science, null) },
                                    onClick = {
                                        menuOpen = false
                                        frozen = null
                                        setFilter(BoardFilter())
                                        BoardSource.setDemo(!demo)
                                    },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (showFab) {
                val src = remember { MutableInteractionSource() }
                val stopLabel = stringResource(R.string.board_fab_stop_desc)
                val startLabel = stringResource(R.string.board_fab_start_desc)
                ExtendedFloatingActionButton(
                    onClick = ::startStop,
                    expanded = fabExpanded,
                    interactionSource = src,
                    modifier = Modifier
                        .pressScale(src, reduced)
                        .semantics { contentDescription = if (running) stopLabel else startLabel },
                    shape = MaterialTheme.shapes.large,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(if (running) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, contentDescription = null) },
                    text = { Text(stringResource(if (running) R.string.board_fab_stop else R.string.board_fab_start)) },
                )
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Box(Modifier.weight(1f)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    item(key = "station", contentType = "station") {
                        StationPanel(capture, liveCount, showCounters = hasData || running, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    if (hasData) {
                        item(key = "search", contentType = "search") {
                            SearchField(query, { query = it })
                        }
                        item(key = "chips", contentType = "chips") {
                            FilterRow(filter, ::setFilter, group, { group = it }, protocols, apps, Modifier.padding(vertical = 4.dp))
                        }
                    }
                    when {
                        !hasData && !running -> item(key = "empty-stopped") {
                            StoppedState(
                                error = capture.error.takeIf { capture.phase == CapturePhase.ERROR },
                                onStart = ::startStop,
                            )
                        }
                        !hasData -> item(key = "empty-quiet") {
                            EmptyState(
                                title = stringResource(R.string.board_empty_quiet_title),
                                body = stringResource(R.string.board_empty_quiet_body),
                            )
                        }
                        sections.isEmpty() -> item(key = "empty-nomatch") {
                            EmptyState(
                                title = stringResource(R.string.board_empty_nomatch_title),
                                body = stringResource(R.string.board_empty_nomatch_body),
                                action = stringResource(R.string.board_empty_clear_filters),
                                onAction = { setFilter(BoardFilter()) },
                            )
                        }
                        else -> sections.forEach { sec ->
                            stickyHeader(key = "h:${sec.key}", contentType = "header") {
                                if (sec.kind == SectionKind.ALL) StickyBoardHeader() else SectionHeader(sec)
                            }
                            items(sec.rows, key = { "${sec.key}:${it.id}" }, contentType = { "row" }) { c ->
                                val itemMod = if (reduced) Modifier else Modifier.animateItem(
                                    fadeInSpec = tween(MotionTokens.Flip, easing = MotionTokens.EaseOut),
                                    placementSpec = tween(MotionTokens.Flip, easing = MotionTokens.EaseOut),
                                    fadeOutSpec = tween(MotionTokens.Press),
                                )
                                SwipeBoardRow(
                                    c = c,
                                    pro = pro,
                                    appBlocked = c.packageName != null && c.packageName in blockedApps,
                                    domainBlocked = c.domain != null && matchingDomainRule(blockedDomains, c.domain!!) != null,
                                    pinned = c.destinationLabel in pins,
                                    onOpen = { onOpenConnection(c.id) },
                                    onToggleApp = { toggleApp(c) },
                                    onToggleDomain = { toggleDomain(c) },
                                    onTogglePin = { PinStore.toggle(c.destinationLabel) },
                                    sweep = sweep,
                                    modifier = itemMod,
                                )
                            }
                        }
                    }
                }
                if (frozen != null) {
                    PausedPill(
                        newCount = newWhilePaused,
                        onResume = { frozen = null; scope.launch { listState.animateScrollToItem(0) } },
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                    )
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.board_clear_title)) },
            text = { Text(stringResource(R.string.board_clear_body)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; frozen = null; store.clear() }) {
                    Text(stringResource(R.string.board_clear_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.board_cancel)) }
            },
        )
    }
}
