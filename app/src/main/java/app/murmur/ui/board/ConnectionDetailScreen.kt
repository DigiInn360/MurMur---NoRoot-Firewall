@file:OptIn(ExperimentalMaterial3Api::class)

package app.murmur.ui.board

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.model.ConnStatus
import app.murmur.core.model.Connection
import app.murmur.ui.components.DigiInnSignature
import app.murmur.ui.components.FlipText
import app.murmur.ui.components.Format
import app.murmur.ui.components.StatusTag
import app.murmur.ui.components.TagKind
import app.murmur.ui.components.label
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.components.tagKind
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun ConnectionDetailScreen(id: Long, onBack: () -> Unit, onOpenApp: (Int) -> Unit) {
    val ctx = LocalContext.current
    val res = ctx.resources
    val store = remember(id) { BoardSource.storeFor(id) }
    val rules = remember(id) { BoardSource.rulesFor(id) }
    val all by store.connections.collectAsStateWithLifecycle()
    val pro by MurmurApp.container.settings.proMode.collectAsStateWithLifecycle()
    val pins by PinStore.pins.collectAsStateWithLifecycle()
    val blockedApps by rules.blockedApps.collectAsStateWithLifecycle()
    val blockedDomains by rules.blockedDomains.collectAsStateWithLifecycle()
    // Keep showing the last copy if the row ages out of the live list while open.
    val last = remember(id) { arrayOfNulls<Connection>(1) }
    val c = all.firstOrNull { it.id == id } ?: store.get(id) ?: last[0]
    if (c != null) last[0] = c

    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()

    fun undoable(message: String, undo: () -> Unit) {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(message, res.getString(R.string.board_undo), withDismissAction = true, duration = SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) undo()
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            TopAppBar(
                scrollBehavior = scroll,
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.detail_back))
                    }
                },
                actions = {
                    if (c != null) {
                        val pinned = c.destinationLabel in pins
                        IconToggleButton(checked = pinned, onCheckedChange = { PinStore.toggle(c.destinationLabel) }) {
                            Icon(
                                if (pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                contentDescription = stringResource(if (pinned) R.string.board_action_unpin else R.string.board_action_pin),
                            )
                        }
                        IconButton(onClick = {
                            clipboard.setText(AnnotatedString(c.destinationLabel))
                            // Android 13+ shows its own clipboard confirmation.
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                scope.launch { snackbar.showSnackbar(res.getString(R.string.detail_copied)) }
                            }
                        }) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.detail_copy))
                        }
                        IconButton(onClick = { share(ctx, summaryText(c), res.getString(R.string.detail_share_title)) }) {
                            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.detail_share))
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
    ) { pad ->
        if (c == null) {
            Box(Modifier.fillMaxSize().padding(pad)) {
                EmptyState(
                    title = stringResource(R.string.detail_missing_title),
                    body = stringResource(R.string.detail_missing_body),
                    action = stringResource(R.string.detail_back),
                    onAction = onBack,
                )
            }
        } else {
        val appBlocked = c.packageName != null && c.packageName in blockedApps
        val domainRule = c.domain?.let { matchingDomainRule(blockedDomains, it) }
        val related = remember(all, c.destinationLabel) { all.filter { it.destinationLabel == c.destinationLabel } }

        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState()),
        ) {
            DepartureTicket(c, Modifier.padding(top = 4.dp, bottom = 16.dp))
            AppLine(c, onOpenApp)
            Actions(
                c = c,
                appBlocked = appBlocked,
                domainRule = domainRule,
                onToggleApp = {
                    val pkg = c.packageName ?: return@Actions
                    val name = c.appLabel ?: pkg
                    val block = !appBlocked
                    rules.setAppBlocked(pkg, block)
                    undoable(res.getString(if (block) R.string.board_snack_app_blocked else R.string.board_snack_app_allowed, name)) {
                        rules.setAppBlocked(pkg, !block)
                    }
                },
                onBlockDomain = { rule ->
                    rules.setDomainBlocked(rule, true)
                    undoable(res.getString(R.string.board_snack_domain_blocked, rule)) { rules.setDomainBlocked(rule, false) }
                },
                onAllowDomain = { rule ->
                    rules.setDomainBlocked(rule, false)
                    undoable(res.getString(R.string.board_snack_domain_allowed, rule)) { rules.setDomainBlocked(rule, true) }
                },
            )
            Facts(c)
            SessionFacts(c, related)
            if (pro) ProSection(c, onExport = { share(ctx, flowNote(c), res.getString(R.string.detail_share_title)) })
            Spacer(Modifier.height(48.dp))
            DigiInnSignature(Modifier.fillMaxWidth())
            Spacer(Modifier.height(24.dp))
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
        }
    }
}

/* ------------------------------------------------------------------ app line */

@Composable
private fun AppLine(c: Connection, onOpenApp: (Int) -> Unit) {
    val s = MaterialTheme.signals
    val name = c.appLabel ?: c.packageName ?: stringResource(R.string.board_unknown_app)
    val desc = stringResource(R.string.detail_app_open_desc, name)
    HorizontalDivider(color = s.rule)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = desc) { onOpenApp(c.uid) }
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppIcon(c.packageName, 40.dp)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (c.packageName != null && c.packageName != name) {
                Text(c.packageName!!, style = MaterialTheme.typography.bodySmall, color = s.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = s.inkMuted)
    }
    HorizontalDivider(color = s.rule)
}

/* ------------------------------------------------------------------ actions */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(
    c: Connection,
    appBlocked: Boolean,
    domainRule: String?,
    onToggleApp: () -> Unit,
    onBlockDomain: (String) -> Unit,
    onAllowDomain: (String) -> Unit,
) {
    val reduced = reducedMotion()
    val s = MaterialTheme.signals
    FlowRow(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val pkg = c.packageName
        if (pkg != null) {
            val name = c.appLabel ?: pkg
            val src = remember { MutableInteractionSource() }
            Button(
                onClick = onToggleApp,
                interactionSource = src,
                modifier = Modifier.heightIn(min = 48.dp).pressScale(src, reduced),
                shape = MaterialTheme.shapes.small,
                colors = if (appBlocked) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(containerColor = s.cancel, contentColor = s.onSignal),
            ) {
                Icon(if (appBlocked) Icons.Outlined.CheckCircle else Icons.Outlined.Block, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(if (appBlocked) R.string.detail_allow_app else R.string.detail_block_app, name),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val domain = c.domain
        if (domain != null) {
            val src = remember { MutableInteractionSource() }
            if (domainRule != null) {
                OutlinedButton(
                    onClick = { onAllowDomain(domainRule) },
                    interactionSource = src,
                    modifier = Modifier.heightIn(min = 48.dp).pressScale(src, reduced),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.detail_allow_domain, domainRule), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                val parent = remember(domain) { parentDomain(domain) }
                var open by remember { mutableStateOf(false) }
                Box {
                    OutlinedButton(
                        onClick = { if (parent == null) onBlockDomain(domain) else open = true },
                        interactionSource = src,
                        modifier = Modifier.heightIn(min = 48.dp).pressScale(src, reduced),
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Icon(Icons.Outlined.Block, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.detail_block_domain))
                        if (parent != null) Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        DropdownMenuItem(
                            text = { MenuTwoLine(stringResource(R.string.detail_block_exact, domain), stringResource(R.string.detail_block_exact_sub)) },
                            onClick = { open = false; onBlockDomain(domain) },
                        )
                        if (parent != null) {
                            DropdownMenuItem(
                                text = { MenuTwoLine(stringResource(R.string.detail_block_wildcard, parent), stringResource(R.string.detail_block_wildcard_sub)) },
                                onClick = { open = false; onBlockDomain("*.$parent") },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuTwoLine(title: String, sub: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.signals.inkMuted)
    }
}

/* ------------------------------------------------------------------ facts */

@Composable
private fun Facts(c: Connection) {
    val now = System.currentTimeMillis()
    val end = if (c.status == ConnStatus.ACTIVE) now else c.lastSeen
    FactRow(stringResource(R.string.detail_started), Format.timeSec(c.firstSeen))
    FactRow(stringResource(R.string.detail_last), Format.timeSec(c.lastSeen))
    FactRow(stringResource(R.string.detail_duration), Format.duration((end - c.firstSeen).coerceAtLeast(0)))
    FactRow(stringResource(R.string.detail_sent), stringResource(R.string.detail_packets, Format.bytes(c.bytesSent), c.pktsSent))
    FactRow(stringResource(R.string.detail_received), stringResource(R.string.detail_packets, Format.bytes(c.bytesRecv), c.pktsRecv))
    FactRow(stringResource(R.string.detail_protocol), listOfNotNull(c.l7, c.proto.name).distinct().joinToString(" · "))
    val country = c.countryCode?.let { cc ->
        val name = Locale("", cc).displayCountry.ifBlank { cc }
        listOfNotNull(Format.flag(cc), name).joinToString("  ")
    } ?: stringResource(R.string.detail_country_unknown)
    FactRow(stringResource(R.string.detail_country), country)
}

/** A label / value line in the board's departure-detail style. Value flips as it updates. */
@Composable
private fun FactRow(label: String, value: String, mono: Boolean = false) {
    val s = MaterialTheme.signals
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = s.inkMuted, modifier = Modifier.weight(0.42f))
            Box(Modifier.weight(0.58f), contentAlignment = Alignment.CenterEnd) {
                FlipText(value, if (mono) BoardText.data else BoardText.figures, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
            }
        }
        HorizontalDivider(color = s.rule, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** Extra: what else the board knows about this destination this session. */
@Composable
private fun SessionFacts(c: Connection, related: List<Connection>) {
    val s = MaterialTheme.signals
    SectionTitle(stringResource(R.string.detail_session))
    val first = related.minOfOrNull { it.firstSeen } ?: c.firstSeen
    val total = related.sumOf { it.totalBytes }
    Text(
        pluralStringResource(R.plurals.detail_session_seen, related.size.coerceAtLeast(1), related.size, Format.time(first), Format.bytes(total)),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    val others = related.filter { it.uid != c.uid }.mapNotNull { it.appLabel ?: it.packageName }.distinct()
    if (others.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.detail_session_apps, others.take(4).joinToString(", ")),
            style = MaterialTheme.typography.bodyMedium,
            color = s.inkMuted,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/* ------------------------------------------------------------------ pro */

@Composable
private fun ProSection(c: Connection, onExport: () -> Unit) {
    val s = MaterialTheme.signals
    SectionTitle(stringResource(R.string.detail_pro))
    HorizontalDivider(color = s.rule)
    FactRow(stringResource(R.string.detail_source), hostPort(c.srcIp, c.srcPort), mono = true)
    FactRow(stringResource(R.string.detail_destination), hostPort(c.dstIp, c.dstPort), mono = true)
    FactRow(stringResource(R.string.detail_ip_version), "IPv${c.ipVersion}", mono = true)
    FactRow(stringResource(R.string.detail_transport), c.proto.name, mono = true)
    FactRow(stringResource(R.string.detail_l7), c.l7 ?: "—", mono = true)

    Text(
        stringResource(R.string.detail_payload),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp).semantics { heading() },
    )
    val payload = c.payloadHead
    if (payload == null || payload.isEmpty()) {
        Text(
            stringResource(R.string.detail_payload_none),
            style = MaterialTheme.typography.bodyMedium,
            color = s.inkMuted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    } else {
        Text(
            pluralStringResource(R.plurals.detail_payload_size, payload.size, payload.size),
            style = MaterialTheme.typography.bodySmall,
            color = s.inkMuted,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        val dump = remember(payload) { hexDump(payload) }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            SelectionContainer {
                Text(
                    dump,
                    style = BoardText.data,
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = false,
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
                )
            }
        }
    }
    val src = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onExport,
        interactionSource = src,
        modifier = Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp).pressScale(src, reducedMotion()),
        shape = MaterialTheme.shapes.small,
    ) {
        Icon(Icons.Outlined.Description, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.detail_export_note))
    }
    Text(
        stringResource(R.string.detail_export_hint),
        style = MaterialTheme.typography.bodySmall,
        color = s.inkMuted,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

private fun hostPort(ip: String, port: Int) = if (ip.contains(':')) "[$ip]:$port" else "$ip:$port"

/** Classic offset / hex / ASCII dump, 8 bytes per line so it reads on a phone (scrolls sideways at large fonts). */
internal fun hexDump(bytes: ByteArray, perLine: Int = 8): String = buildString {
    var off = 0
    while (off < bytes.size) {
        val end = minOf(off + perLine, bytes.size)
        append(String.format(Locale.US, "%04x  ", off))
        for (i in off until off + perLine) {
            if (i < end) append(String.format(Locale.US, "%02x ", bytes[i].toInt() and 0xFF)) else append("   ")
        }
        append(' ')
        for (i in off until end) {
            val b = bytes[i].toInt() and 0xFF
            append(if (b in 0x20..0x7E) b.toChar() else '.')
        }
        if (end < bytes.size) append('\n')
        off = end
    }
}

/* ------------------------------------------------------------------ share */

private fun share(ctx: android.content.Context, text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(send, title))
}

/** Plain-language summary for "Share". */
private fun summaryText(c: Connection): String = buildString {
    append(c.appLabel ?: c.packageName ?: "Unknown app").append(" → ").append(c.destinationLabel).append('\n')
    val tag = c.tagKind()
    append("Status: ").append(tag.name.lowercase().replaceFirstChar { it.uppercase() })
    c.blockReason?.let { append(" · ").append(it.label()) }
    append('\n')
    c.threat?.let { append("Listed by ").append(it.listName).append(" (").append(it.indicator).append(")\n") }
    append("Seen ").append(Format.timeSec(c.firstSeen)).append(" – ").append(Format.timeSec(c.lastSeen)).append('\n')
    append("Sent ").append(Format.bytes(c.bytesSent)).append(", received ").append(Format.bytes(c.bytesRecv)).append('\n')
    append("Protocol: ").append(listOfNotNull(c.l7, c.proto.name).distinct().joinToString(" / "))
    c.countryCode?.let { append(" · Country: ").append(it) }
    append("\n— observed on-device by Murmur")
}

/** Technical record of one flow for Pro users. */
private fun flowNote(c: Connection): String = buildString {
    append("Murmur flow note\n")
    append("app      ").append(c.packageName ?: "-").append(" (uid ").append(c.uid).append(")\n")
    append("flow     ").append(c.proto.name).append(" IPv").append(c.ipVersion).append("  ")
        .append(hostPort(c.srcIp, c.srcPort)).append(" -> ").append(hostPort(c.dstIp, c.dstPort)).append('\n')
    append("host     ").append(c.domain ?: "-").append('\n')
    append("l7       ").append(c.l7 ?: "-").append('\n')
    append("status   ").append(c.status.name).append(c.blockReason?.let { " / $it" } ?: "").append('\n')
    c.threat?.let { append("threat   ").append(it.listName).append(": ").append(it.indicator).append('\n') }
    append("first    ").append(c.firstSeen).append(" (").append(Format.timeSec(c.firstSeen)).append(")\n")
    append("last     ").append(c.lastSeen).append(" (").append(Format.timeSec(c.lastSeen)).append(")\n")
    append("tx       ").append(c.bytesSent).append(" B / ").append(c.pktsSent).append(" pkts\n")
    append("rx       ").append(c.bytesRecv).append(" B / ").append(c.pktsRecv).append(" pkts\n")
    c.payloadHead?.takeIf { it.isNotEmpty() }?.let { append("\npayload head (").append(it.size).append(" B)\n").append(hexDump(it, 16)).append('\n') }
}
