package app.murmur.ui.stats

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.model.CapturePhase
import app.murmur.core.pcap.ExportFiles
import app.murmur.core.pcap.TableFormat
import app.murmur.core.stats.DayTotals
import app.murmur.core.stats.KeyStat
import app.murmur.core.stats.MinuteBucket
import app.murmur.core.stats.StatsHub
import app.murmur.core.stats.StatsSnapshot
import app.murmur.core.stats.TrackerCatalog
import app.murmur.ui.components.DigiInnSignature
import app.murmur.ui.components.Format
import app.murmur.ui.components.SplitFlapDisplay
import app.murmur.ui.components.StatusTag
import app.murmur.ui.components.TagKind
import app.murmur.ui.nav.LocalCaptureActions
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.NightSignals
import app.murmur.ui.theme.signals
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private enum class TrafficMode { CONNECTIONS, DATA }
private enum class Breakdown { COUNTRY, PROTOCOL }

private fun plural(n: Int, one: String, many: String) = StatFmt.plural(n, one, many)

/** The weekly-report style summary, in plain sentences. Also what "Share summary" sends. */
private fun sessionSummary(s: StatsSnapshot, full: Boolean): String = buildString {
    val t = s.total
    val since = s.sessionStart?.let { Format.time(it) } ?: "—"
    append("Since $since, ${plural(s.apps.size, "app", "apps")} made ${plural(t.connections, "connection", "connections")} ")
    append("and moved ${Format.bytes(s.bytesRecv)} down and ${Format.bytes(s.bytesSent)} up. ")
    append("${StatFmt.count(t.blocked)} were cancelled (${StatFmt.percent(t.blocked, t.connections)}). ")
    if (t.threats > 0) append("${plural(t.threats, "connection", "connections")} matched a threat list. ")
    else append("None matched a threat list. ")
    val trackerApps = s.apps.count { it.trackerCompanies > 0 }
    if (s.trackers.isNotEmpty()) {
        append("${plural(trackerApps, "app", "apps")} contacted ${plural(s.trackers.size, "tracking company", "tracking companies")}")
        append(", most often ${s.trackers.first().company}.")
    }
    if (full) {
        append("\n\nTop apps by data:\n")
        s.apps.take(5).forEach { append("• ${it.label}: ${Format.bytes(it.tally.bytes)}, ${plural(it.tally.connections, "connection", "connections")}\n") }
        if (s.trackers.isNotEmpty()) {
            append("\nTracking companies:\n")
            s.trackers.take(5).forEach { append("• ${it.company}: ${it.appLabels.joinToString()}\n") }
        }
        append("\nCounted on-device by Murmur, a DigiInn360 security product.")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(onOpenApp: (Int) -> Unit) {
    val container = MurmurApp.container
    val stats = remember { StatsHub.get() }
    val snap by stats.snapshot.collectAsState()
    val days by stats.days.days.collectAsState()
    val pro by container.settings.proMode.collectAsState()
    val captureState by container.connections.state.collectAsState()
    val blockedDomains by container.rules.blockedDomains.collectAsState()
    val capture = LocalCaptureActions.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var menu by remember { mutableStateOf(false) }

    val chooserTitle = stringResource(R.string.st_share_chooser)
    val saved = stringResource(R.string.st_saved)
    val failed = stringResource(R.string.st_save_failed)
    fun shareTable(format: TableFormat) = scope.launch {
        val f = ExportFiles.writeTableFile(ctx, container.connections.connections.value, format)
        ctx.startActivity(ExportFiles.shareIntent(ctx, f, chooserTitle))
    }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(TableFormat.CSV.mime)) { uri ->
        if (uri != null) scope.launch {
            snackbar.showSnackbar(if (ExportFiles.writeTableTo(ctx, container.connections.connections.value, TableFormat.CSV, uri)) saved else failed)
        }
    }
    val saveJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(TableFormat.JSON.mime)) { uri ->
        if (uri != null) scope.launch {
            snackbar.showSnackbar(if (ExportFiles.writeTableTo(ctx, container.connections.connections.value, TableFormat.JSON, uri)) saved else failed)
        }
    }
    val running = captureState.phase == CapturePhase.RUNNING

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.st_title), style = MaterialTheme.typography.headlineSmall) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Outlined.FileDownload, contentDescription = stringResource(R.string.st_export))
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.st_share_csv)) }, onClick = { menu = false; shareTable(TableFormat.CSV) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.st_share_json)) }, onClick = { menu = false; shareTable(TableFormat.JSON) })
                            DropdownMenuItem(text = { Text(stringResource(R.string.st_save_csv)) }, onClick = { menu = false; saveCsv.launch(ExportFiles.suggestedTableName() + ".csv") })
                            DropdownMenuItem(text = { Text(stringResource(R.string.st_save_json)) }, onClick = { menu = false; saveJson.launch(ExportFiles.suggestedTableName() + ".json") })
                        }
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (snap.total.connections == 0) {
                item(key = "empty") {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(stringResource(R.string.st_empty_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            stringResource(R.string.st_empty_body),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.signals.inkMuted,
                            modifier = Modifier.padding(top = 6.dp, bottom = 12.dp),
                        )
                        if (captureState.phase != CapturePhase.RUNNING && captureState.phase != CapturePhase.STARTING) {
                            Button(onClick = capture.start, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.sh_start_monitoring))
                            }
                        }
                    }
                }
            } else {
                item(key = "session") {
                    SessionBoard(snap, running) { text ->
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                    }
                }
                item(key = "traffic") { TrafficSection(snap.minutes) }
                rankSections(snap, pro, onOpenApp)
                if (snap.trackers.isNotEmpty()) {
                    item(key = "trackers") {
                        TrackersSection(
                            snap = snap,
                            blockedDomains = blockedDomains,
                            onToggle = { company, block ->
                                val domains = TrackerCatalog.domainsOf(company)
                                val apply: (Boolean) -> Unit = { b ->
                                    domains.forEach { d -> container.rules.setDomainBlocked(d, b); container.rules.setDomainBlocked("*.$d", b) }
                                }
                                apply(block)
                                scope.launch {
                                    val msg = if (block) ctx.getString(R.string.st_company_blocked, domains.size, company) else ctx.getString(R.string.st_company_unblocked, company)
                                    if (snackbar.showSnackbar(msg, actionLabel = ctx.getString(R.string.st_undo), withDismissAction = true) == SnackbarResult.ActionPerformed) apply(!block)
                                }
                            },
                        )
                    }
                }
            }
            if (days.isNotEmpty()) item(key = "week") { WeekSection(days) }
            item(key = "pcap") {
                if (pro) PcapSection(container.pcapRecorder, captureState.phase, snackbar)
                else {
                    StatSection(stringResource(R.string.st_pcap))
                    StatNote(stringResource(R.string.st_pcap_pro_hint))
                }
            }
            item(key = "signature") {
                DigiInnSignature(Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 8.dp))
            }
        }
    }
}

// ---- Session board --------------------------------------------------------------------------

/**
 * The session as a small departure board: three split-flap lines (connections, cancelled, data)
 * over a share bar of how this session's connections ended. The tiles are this screen's one
 * authored moment: they fold over as the counters grow.
 */
@Composable
private fun SessionBoard(snap: StatsSnapshot, running: Boolean, onShare: (String) -> Unit) {
    val s = MaterialTheme.signals
    val t = snap.total
    StatSection(stringResource(R.string.st_report_title)) {
        TextButton(onClick = { onShare(sessionSummary(snap, full = true)) }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(R.string.st_share_report))
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.st_since, snap.sessionStart?.let { Format.time(it) } ?: "—"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (running) StatusTag(TagKind.LIVE)
            }
            FlapLine(stringResource(R.string.st_board_connections), StatFmt.count(t.connections), minChars = 5)
            FlapLine(stringResource(R.string.st_board_cancelled), StatFmt.count(snap.cancelledCount), minChars = 5, accent = NightSignals.cancel)
            if (snap.threatCount > 0) {
                FlapLine(stringResource(R.string.st_board_threats), StatFmt.count(snap.threatCount), minChars = 5, accent = NightSignals.threat)
            }
            FlapLine(stringResource(R.string.st_board_data), Format.bytes(snap.bytesSent + snap.bytesRecv), minChars = 8)

            ShareBar(
                listOf(
                    snap.allowedCount.toDouble() to s.go,
                    snap.cancelledCount.toDouble() to s.cancel,
                    snap.threatCount.toDouble() to s.threat,
                ),
                Modifier.padding(top = 6.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ShareLine(stringResource(R.string.st_legend_allowed), s.go, snap.allowedCount, t.connections)
                ShareLine(stringResource(R.string.st_legend_cancelled), s.cancel, snap.cancelledCount, t.connections)
                if (snap.threatCount > 0) ShareLine(stringResource(R.string.st_legend_threat), s.threat, snap.threatCount, t.connections)
            }
        }
    }
    Text(
        sessionSummary(snap, full = false),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
    )
}

/** One board line: label on the left, split-flap tiles on the right. */
@Composable
private fun FlapLine(label: String, value: String, minChars: Int, accent: Color? = null) {
    // Tiles are a fixed-size graphic, so the glyph is sized in dp to always fit its tile;
    // the value is also spoken (tile semantics) and written in the summary below, which scales.
    val tileW: Dp = 20.dp
    val tileH: Dp = 30.dp
    val glyph = with(LocalDensity.current) { 21.dp.toSp() }
    val padded = value.padStart(minChars)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 12.dp),
        )
        SplitFlapDisplay(
            text = padded,
            tileWidth = tileW,
            tileHeight = tileH,
            fontSize = glyph,
            accentIndex = if (accent != null) padded.indices.toSet() else emptySet(),
            accent = accent ?: NightSignals.cancel,
        )
    }
}

@Composable
private fun ShareLine(label: String, color: Color, n: Int, whole: Int) {
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Legend(listOf(ChartSeries(label, color)), Modifier.weight(1f))
        Text("${StatFmt.count(n)}  ·  ${StatFmt.percent(n, whole)}", style = BoardText.figures, color = MaterialTheme.colorScheme.onSurface)
    }
}

// ---- Per-minute chart -----------------------------------------------------------------------

/** Window of the last hour worth showing: from just before the first activity, at least 15 minutes. */
private fun visibleWindow(minutes: List<MinuteBucket>): List<MinuteBucket> {
    if (minutes.isEmpty()) return minutes
    val first = minutes.indexOfFirst { it.allowed + it.blocked + it.threats > 0 || it.bytes > 0 }
    val n = if (first < 0) 15 else (minutes.size - first + 2).coerceIn(15, minutes.size)
    return minutes.takeLast(n.coerceAtMost(minutes.size))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrafficSection(all: List<MinuteBucket>) {
    var mode by rememberSaveable { mutableStateOf(TrafficMode.CONNECTIONS) }
    val s = MaterialTheme.signals
    val ink = MaterialTheme.colorScheme.onSurface
    val minutes = visibleWindow(all)
    StatSection(stringResource(R.string.st_per_minute))
    StatNote(stringResource(R.string.st_window, minutes.size))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        TrafficMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { mode = m },
                shape = SegmentedButtonDefaults.itemShape(i, TrafficMode.entries.size, MaterialTheme.shapes.small),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(if (m == TrafficMode.DATA) R.string.st_mode_data else R.string.st_mode_connections)) }
        }
    }
    Spacer(Modifier.height(8.dp))
    val now = stringResource(R.string.st_now)
    val step = when {
        minutes.size <= 20 -> 5
        minutes.size <= 40 -> 10
        else -> 15
    }
    val cal = remember { Calendar.getInstance() }
    fun axis(i: Int): String? {
        if (i == minutes.lastIndex) return now
        if (i > minutes.lastIndex - 3) return null       // keep clear of "now"
        cal.timeInMillis = minutes[i].minuteStart
        return if (cal.get(Calendar.MINUTE) % step == 0) Format.time(minutes[i].minuteStart) else null
    }
    val xTitle = stringResource(R.string.st_x_time)
    if (mode == TrafficMode.DATA) {
        val down = stringResource(R.string.st_down)
        val up = stringResource(R.string.st_up)
        val total = minutes.sumOf { it.bytes }
        val peak = minutes.maxByOrNull { it.bytes }
        val bars = minutes.mapIndexed { i, m ->
            ChartBar(
                listOf(m.bytesRecv.toDouble(), m.bytesSent.toDouble()), axis(i),
                "${Format.time(m.minuteStart)}  ·  ${Format.bytes(m.bytesRecv)} down, ${Format.bytes(m.bytesSent)} up",
            )
        }
        val headline = "${Format.bytes(total)} in ${minutes.size} min" +
            (peak?.takeIf { it.bytes > 0 }?.let { "  ·  peak ${Format.bytes(it.bytes)} at ${Format.time(it.minuteStart)}" } ?: "")
        StackedBarChart(
            bars = bars,
            series = listOf(ChartSeries(down, ink), ChartSeries(up, s.inkMuted)),
            yLabel = { Format.bytes(it.toLong()) },
            summary = "Stacked bar chart of data per minute, down and up, over the last ${minutes.size} minutes. $headline.",
            defaultReadout = headline,
            minYMax = 1024.0,
            yTitle = stringResource(R.string.st_y_data),
            xTitle = xTitle,
        )
    } else {
        val allowed = stringResource(R.string.st_legend_allowed)
        val cancelled = stringResource(R.string.st_legend_cancelled)
        val threat = stringResource(R.string.st_legend_threat)
        val total = minutes.sumOf { it.allowed + it.blocked + it.threats }
        val blocked = minutes.sumOf { it.blocked }
        val threats = minutes.sumOf { it.threats }
        val bars = minutes.mapIndexed { i, m ->
            ChartBar(
                listOf(m.allowed.toDouble(), m.blocked.toDouble(), m.threats.toDouble()), axis(i),
                "${Format.time(m.minuteStart)}  ·  ${m.allowed} allowed, ${m.blocked} cancelled" + if (m.threats > 0) ", ${m.threats} threat" else "",
            )
        }
        val headline = "${plural(total, "connection", "connections")}  ·  $blocked cancelled" +
            if (threats > 0) "  ·  $threats threat" else ""
        StackedBarChart(
            bars = bars,
            series = buildList {
                add(ChartSeries(allowed, s.go)); add(ChartSeries(cancelled, s.cancel))
                if (threats > 0) add(ChartSeries(threat, s.threat))
            },
            yLabel = { StatFmt.count(it.toLong()) },
            summary = "Stacked bar chart of new connections per minute over the last ${minutes.size} minutes: allowed and cancelled. $headline.",
            defaultReadout = headline,
            minYMax = 2.0,
            yTitle = stringResource(R.string.st_y_connections),
            xTitle = xTitle,
        )
    }
}

// ---- Ranked board rows ----------------------------------------------------------------------

@Composable
private fun detail(parts: List<String>, cancelled: Int): AnnotatedString {
    val red = MaterialTheme.signals.cancel
    return buildAnnotatedString {
        parts.forEachIndexed { i, p ->
            if (i > 0) append("  ·  ")
            append(p)
        }
        if (cancelled > 0) {
            if (parts.isNotEmpty()) append("  ·  ")
            withStyle(SpanStyle(color = red)) { append("${StatFmt.count(cancelled)} cancelled") }
        }
    }
}

private fun LazyListScope.rankSections(snap: StatsSnapshot, pro: Boolean, onOpenApp: (Int) -> Unit) {
    val totalBytes = (snap.bytesSent + snap.bytesRecv).coerceAtLeast(1)
    item(key = "apps") {
        var all by rememberSaveable { mutableStateOf(false) }
        val openLabel = stringResource(R.string.st_open_app)
        StatSection(stringResource(R.string.st_top_apps))
        StatNote(stringResource(R.string.st_top_apps_body))
        snap.apps.take(if (all) 30 else 6).forEachIndexed { i, a ->
            val share = StatFmt.percent(a.tally.bytes, totalBytes)
            RankRow(
                rank = i + 1,
                leading = { StatAppIcon(a.packageName, a.label, 36.dp) },
                title = a.label,
                detail = detail(
                    buildList {
                        add(plural(a.tally.connections, "connection", "connections"))
                        if (a.countries > 0) add(plural(a.countries, "country", "countries"))
                        if (a.trackerCompanies > 0) add(plural(a.trackerCompanies, "tracker", "trackers"))
                        if (pro && a.packageName != null) add(a.packageName)
                    },
                    a.tally.blocked,
                ),
                figure = Format.bytes(a.tally.bytes),
                share = stringResource(R.string.st_of_data, share),
                fraction = a.tally.bytes.toFloat() / totalBytes,
                onClickLabel = openLabel,
                onClick = { onOpenApp(a.uid) },
            )
        }
        ShowMore(snap.apps.size, 6, all) { all = it }
    }
    item(key = "dest") {
        var all by rememberSaveable { mutableStateOf(false) }
        StatSection(stringResource(R.string.st_destinations))
        snap.destinations.take(if (all) 30 else 6).forEachIndexed { i, d ->
            RankRow(
                rank = i + 1,
                title = d.key,
                detail = detail(
                    buildList {
                        add(plural(d.apps, "app", "apps"))
                        add(plural(d.tally.connections, "connection", "connections"))
                        TrackerCatalog.companyFor(d.key)?.let { add(it) }
                    },
                    d.tally.blocked,
                ),
                figure = Format.bytes(d.tally.bytes),
                share = stringResource(R.string.st_of_data, StatFmt.percent(d.tally.bytes, totalBytes)),
                fraction = d.tally.bytes.toFloat() / totalBytes,
                barColor = if (d.tally.connections > 0 && d.tally.blocked == d.tally.connections) MaterialTheme.signals.cancel else Color.Unspecified,
            )
        }
        ShowMore(snap.destinations.size, 6, all) { all = it }
    }
    if (snap.countries.isNotEmpty() || snap.protocols.isNotEmpty()) item(key = "breakdown") {
        BreakdownSection(snap.countries, snap.protocols, totalBytes)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BreakdownSection(countries: List<KeyStat>, protocols: List<KeyStat>, totalBytes: Long) {
    var by by rememberSaveable { mutableStateOf(if (countries.isNotEmpty()) Breakdown.COUNTRY else Breakdown.PROTOCOL) }
    var all by rememberSaveable { mutableStateOf(false) }
    StatSection(stringResource(R.string.st_breakdown))
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Breakdown.entries.forEachIndexed { i, b ->
            SegmentedButton(
                selected = by == b,
                onClick = { by = b; all = false },
                shape = SegmentedButtonDefaults.itemShape(i, Breakdown.entries.size, MaterialTheme.shapes.small),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(if (b == Breakdown.COUNTRY) R.string.st_by_country else R.string.st_by_protocol)) }
        }
    }
    Spacer(Modifier.height(8.dp))
    if (by == Breakdown.COUNTRY) {
        StatNote(stringResource(R.string.st_breakdown_country_body))
        countries.take(if (all) 30 else 6).forEachIndexed { i, c ->
            RankRow(
                rank = i + 1,
                leading = Format.flag(c.key)?.let { f -> { Text(f, style = MaterialTheme.typography.titleLarge, modifier = Modifier.width(32.dp)) } },
                title = StatFmt.country(c.key),
                detail = detail(listOf(plural(c.apps, "app", "apps"), plural(c.tally.connections, "connection", "connections")), c.tally.blocked),
                figure = Format.bytes(c.tally.bytes),
                share = stringResource(R.string.st_of_data, StatFmt.percent(c.tally.bytes, totalBytes)),
                fraction = c.tally.bytes.toFloat() / totalBytes,
            )
        }
        ShowMore(countries.size, 6, all) { all = it }
    } else {
        StatNote(stringResource(R.string.st_breakdown_protocol_body))
        val totalConn = protocols.sumOf { it.tally.connections }.coerceAtLeast(1)
        protocols.take(8).forEachIndexed { i, p ->
            RankRow(
                rank = i + 1,
                title = p.key,
                detail = detail(listOf(plural(p.apps, "app", "apps"), Format.bytes(p.tally.bytes)), p.tally.blocked),
                figure = StatFmt.count(p.tally.connections),
                share = stringResource(R.string.st_of_connections, StatFmt.percent(p.tally.connections, totalConn)),
                fraction = p.tally.connections.toFloat() / totalConn,
            )
        }
    }
}

@Composable
private fun ShowMore(size: Int, collapsed: Int, all: Boolean, onChange: (Boolean) -> Unit) {
    if (size <= collapsed) return
    TextButton(onClick = { onChange(!all) }, modifier = Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) {
        Text(if (all) stringResource(R.string.st_show_less) else stringResource(R.string.st_show_all, size.coerceAtMost(30)))
    }
}

@Composable
private fun TrackersSection(snap: StatsSnapshot, blockedDomains: Set<String>, onToggle: (String, Boolean) -> Unit) {
    StatSection(stringResource(R.string.st_trackers))
    StatNote(stringResource(R.string.st_trackers_body))
    val total = snap.trackers.sumOf { it.tally.connections }.coerceAtLeast(1)
    snap.trackers.take(12).forEachIndexed { i, t ->
        val blocked = TrackerCatalog.domainsOf(t.company).all { it in blockedDomains }
        RankRow(
            rank = i + 1,
            title = t.company,
            detail = AnnotatedString(t.appLabels.joinToString(", ")),
            figure = StatFmt.count(t.tally.connections),
            fraction = t.tally.connections.toFloat() / total,
            barColor = if (blocked) MaterialTheme.signals.cancel else Color.Unspecified,
            trailing = {
                TextButton(onClick = { onToggle(t.company, !blocked) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (blocked) R.string.st_unblock_company else R.string.st_block_company))
                }
            },
        )
    }
}

@Composable
private fun WeekSection(days: List<DayTotals>) {
    val s = MaterialTheme.signals
    val keyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val dayFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
    val byKey = days.associateBy { it.day }
    val cal = Calendar.getInstance()
    val week = (6 downTo 0).map { back ->
        val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -back) }
        val key = keyFmt.format(c.time)
        Triple(dayFmt.format(c.time), key, byKey[key] ?: DayTotals(key))
    }
    val total = week.sumOf { it.third.connections }
    val blocked = week.sumOf { it.third.blocked }
    val trackers = week.sumOf { it.third.trackerConnections }
    StatSection(stringResource(R.string.st_week))
    StatNote(stringResource(R.string.st_week_body))
    val headline = "${plural(total, "connection", "connections")}  ·  $blocked cancelled  ·  $trackers to trackers"
    StackedBarChart(
        bars = week.map { (label, _, d) ->
            ChartBar(
                listOf(d.allowed.toDouble(), d.blocked.toDouble(), d.threats.toDouble()), label,
                "$label  ·  ${d.connections} connections, ${d.blocked} cancelled, ${d.threats} threat, ${Format.bytes(d.bytes)}",
            )
        },
        series = listOf(
            ChartSeries(stringResource(R.string.st_legend_allowed), s.go),
            ChartSeries(stringResource(R.string.st_legend_cancelled), s.cancel),
            ChartSeries(stringResource(R.string.st_legend_threat), s.threat),
        ),
        yLabel = { StatFmt.count(it.toLong()) },
        summary = "Stacked bar chart of connections per day over the last 7 days. $headline.",
        defaultReadout = headline,
        height = 160.dp,
        minYMax = 2.0,
        yTitle = stringResource(R.string.st_y_connections),
    )
}
