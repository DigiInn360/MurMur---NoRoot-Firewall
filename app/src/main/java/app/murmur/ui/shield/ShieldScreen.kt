package app.murmur.ui.shield

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.model.CapturePhase
import app.murmur.core.model.Connection
import app.murmur.core.stats.NewCountryEvent
import app.murmur.core.stats.StatsHub
import app.murmur.core.threat.ListCategory
import app.murmur.core.threat.ThreatListStatus
import app.murmur.ui.components.BoardHeader
import app.murmur.ui.components.BoardRow
import app.murmur.ui.components.DigiInnSignature
import app.murmur.ui.components.Format
import app.murmur.ui.components.StatusTag
import app.murmur.ui.components.TagKind
import app.murmur.ui.nav.LocalCaptureActions
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals

/** Plain-language meaning of a list's category, shown under each group of hits. */
private fun ListCategory.meaning(): String = when (this) {
    ListCategory.TEST -> "A harmless vendor test domain. Seeing it means the shield is working."
    ListCategory.MALWARE -> "The destination has been reported for spreading malware."
    ListCategory.PHISHING -> "The destination has been reported for imitating a real site to steal logins."
    ListCategory.BOTNET -> "The address has been reported as a server that controls infected devices."
    ListCategory.COMPROMISED_IP -> "The address belongs to a machine or network reported as hacked or abusive."
    ListCategory.ADS_TRACKERS -> "The destination is on an ad and tracker list you turned on."
}

/** Name of the strict Private DNS (DNS over TLS) host, or null when it is off or automatic. */
private fun strictPrivateDns(ctx: Context): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return null
    return try {
        @Suppress("DEPRECATION")
        cm.allNetworks.firstNotNullOfOrNull { cm.getLinkProperties(it)?.privateDnsServerName }
    } catch (_: SecurityException) { null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShieldScreen(onOpenConnection: (Long) -> Unit) {
    val container = MurmurApp.container
    val store = container.threatStore
    val stats = remember { StatsHub.get() }
    val ctx = LocalContext.current
    val capture = LocalCaptureActions.current

    val lists by store.lists.collectAsState()
    val updating by store.updating.collectAsState()
    val autoUpdate by store.autoUpdate.collectAsState()
    val activeRules by store.activeRules.collectAsState()
    val blockThreats by container.settings.blockThreats.collectAsState()
    val pro by container.settings.proMode.collectAsState()
    val lockdown by container.rules.lockdown.collectAsState()
    val captureState by container.connections.state.collectAsState()
    val snap by stats.snapshot.collectAsState()
    val newCountries by stats.countryLedger.events.collectAsState()

    // Re-read Private DNS whenever the screen comes back (the user may have just changed it).
    var privateDns by remember { mutableStateOf<String?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { privateDns = strictPrivateDns(ctx) }
    }

    val hits = snap.threatConnections
    val groups = remember(hits) { hits.groupBy { it.threat!!.listName }.entries.sortedByDescending { it.value.size } }
    val enabledLists = lists.count { it.enabled }
    val running = captureState.phase == CapturePhase.RUNNING || captureState.phase == CapturePhase.STARTING
    val shieldState = when {
        enabledLists == 0 -> ShieldState.OFF
        !running -> ShieldState.PAUSED
        !blockThreats -> ShieldState.WATCHING
        else -> ShieldState.PROTECTED
    }
    val lastUpdated = remember(lists) { lists.filter { it.enabled }.mapNotNull { it.lastUpdated }.maxOrNull() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sh_title), style = MaterialTheme.typography.headlineSmall) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(bottom = 40.dp)) {
            // ---- 1. DigiInn360 Shield status panel ----
            item(key = "status") {
                ShieldStatusPanel(
                    state = shieldState,
                    activeRules = activeRules,
                    enabledLists = enabledLists,
                    lastUpdated = lastUpdated,
                    updating = updating,
                    hits = hits.size,
                    onStartMonitoring = if (running) null else capture.start,
                )
            }

            // ---- 2. What it caught, under the list that caught it ----
            if (hits.isNotEmpty()) {
                item(key = "hits-title") {
                    SectionTitle(stringResource(R.string.sh_caught))
                    Explainer(stringResource(if (blockThreats) R.string.sh_status_cancelled else R.string.sh_status_allowed))
                    BoardHeader()
                }
                for ((listName, conns) in groups) {
                    item(key = "g-$listName") { ThreatGroupHeader(listName, conns, lists, pro) }
                    items(conns, key = { "h-${it.id}" }) { c ->
                        BoardRow(c, onClick = { onOpenConnection(c.id) }, pro = pro)
                    }
                }
            }

            // ---- 3. Protection ----
            item(key = "protection") {
                SectionTitle(stringResource(R.string.sh_protection))
                Group {
                    SwitchRow(
                        title = stringResource(R.string.sh_block_threats),
                        body = stringResource(R.string.sh_block_threats_body),
                        checked = blockThreats,
                        onCheckedChange = container.settings::setBlockThreats,
                    )
                    GroupDivider()
                    SwitchRow(
                        title = stringResource(R.string.sh_lockdown),
                        body = stringResource(R.string.sh_lockdown_body),
                        checked = lockdown,
                        onCheckedChange = container.rules::setLockdown,
                    )
                }
            }

            privateDns?.let { host ->
                item(key = "dns") { PrivateDnsAdvisory(host) }
            }

            // ---- 4. Lists ----
            item(key = "lists") {
                SectionTitle(stringResource(R.string.sh_lists)) {
                    if (updating) {
                        Row(
                            Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(R.string.sh_updating), style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        OutlinedButton(onClick = store::updateNow, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.sh_update_now))
                        }
                    }
                }
                Group {
                    lists.forEach { status ->
                        ThreatListRow(status, pro) { store.setEnabled(status.def.id, it) }
                        GroupDivider()
                    }
                    SwitchRow(
                        title = stringResource(R.string.sh_auto_update),
                        body = stringResource(R.string.sh_auto_update_body),
                        checked = autoUpdate,
                        onCheckedChange = store::setAutoUpdate,
                    )
                }
            }

            // ---- 5. Extra: new countries ----
            if (newCountries.isNotEmpty()) {
                item(key = "nc-title") {
                    SectionTitle(stringResource(R.string.sh_new_countries)) {
                        TextButton(onClick = stats.countryLedger::dismissAll, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.sh_clear))
                        }
                    }
                    Explainer(stringResource(R.string.sh_new_countries_body))
                }
                items(newCountries.take(20), key = { "nc-${it.packageName}-${it.countryCode}" }) { ev ->
                    NewCountryRow(ev) { onOpenConnection(ev.connectionId) }
                }
            }

            // ---- 6. How it works + signature ----
            item(key = "how") {
                SectionTitle(stringResource(R.string.sh_how_title))
                HowShieldWorks()
            }
            item(key = "signature") {
                DigiInnSignature(Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 8.dp))
            }
        }
    }
}

@Composable
private fun ThreatGroupHeader(listName: String, conns: List<Connection>, lists: List<ThreatListStatus>, pro: Boolean) {
    val category = lists.firstOrNull { it.def.name == listName }?.def?.category
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusTag(TagKind.THREAT)
            Text(listName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            Text(
                pluralStringResource(R.plurals.sh_group_count, conns.size, conns.size),
                style = BoardText.figures,
                color = MaterialTheme.signals.inkMuted,
            )
        }
        category?.let {
            Text(it.meaning(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.signals.inkMuted, modifier = Modifier.padding(top = 4.dp))
        }
        if (pro) {
            val indicators = conns.mapNotNull { c -> c.threat?.let { "${it.indicator} (${it.kind.name.lowercase()})" } }.distinct()
            Text(
                stringResource(R.string.sh_indicators),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.signals.inkMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(indicators.take(8).joinToString("\n"), style = BoardText.data, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun PrivateDnsAdvisory(host: String) {
    val ctx = LocalContext.current
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
                Text(stringResource(R.string.sh_private_dns_title, host), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                stringResource(R.string.sh_private_dns_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            TextButton(
                onClick = {
                    try { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
                    catch (_: ActivityNotFoundException) { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                },
                modifier = Modifier.heightIn(min = 48.dp).padding(top = 4.dp),
            ) { Text(stringResource(R.string.sh_private_dns_action)) }
        }
    }
}

@Composable
private fun NewCountryRow(ev: NewCountryEvent, onClick: () -> Unit) {
    val where = listOfNotNull(Format.flag(ev.countryCode), ShieldFormat.country(ev.countryCode)).joinToString(" ")
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.Public, contentDescription = null, tint = MaterialTheme.signals.inkMuted)
        Text(
            stringResource(R.string.sh_new_country_row, ev.appLabel, where),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(Format.time(ev.at), style = BoardText.figures, color = MaterialTheme.signals.inkMuted)
    }
}
