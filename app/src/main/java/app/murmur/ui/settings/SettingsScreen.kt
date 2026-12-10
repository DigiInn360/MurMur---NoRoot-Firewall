package app.murmur.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.VpnLock
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import app.murmur.ui.components.DigiInnLogo
import app.murmur.ui.components.DigiInnMark
import app.murmur.ui.components.DigiInnSignature
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.murmur.BuildConfig
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.settings.DnsPresets
import app.murmur.core.settings.MurmurLinks
import app.murmur.ui.components.MotionTokens
import app.murmur.ui.components.reducedMotion
import app.murmur.ui.onboarding.VpnDisclosureDialog
import app.murmur.ui.theme.signals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class Page { MAIN, LICENSES }

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    var page by rememberSaveable { mutableStateOf(Page.MAIN) }
    val reduced = reducedMotion()
    BackHandler(enabled = page != Page.MAIN) { page = Page.MAIN }
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            else fadeIn(tween(MotionTokens.Screen - 80, delayMillis = 60)) togetherWith fadeOut(tween(100))
        },
        label = "settings-page",
    ) { p ->
        when (p) {
            Page.MAIN -> MainSettings(onBack = onBack, onOpenLicenses = { page = Page.LICENSES })
            Page.LICENSES -> LicensesScreen(onBack = { page = Page.MAIN })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainSettings(onBack: () -> Unit, onOpenLicenses: () -> Unit) {
    val ctx = LocalContext.current
    val container = MurmurApp.container
    val settings = container.settingsStore
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun toast(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }

    val theme by settings.theme.collectAsState()
    val pro by settings.proMode.collectAsState()
    val blockThreats by settings.blockThreats.collectAsState()
    val boot by settings.autoStartOnBoot.collectAsState()
    val dns by settings.dnsServer.collectAsState()

    var batteryExempt by remember { mutableStateOf(isBatteryExempt(ctx)) }
    LifecycleResumeEffect(Unit) {
        batteryExempt = isBatteryExempt(ctx)
        onPauseOrDispose { }
    }

    var showDns by rememberSaveable { mutableStateOf(false) }
    var showClear by rememberSaveable { mutableStateOf(false) }
    var showDisclosure by rememberSaveable { mutableStateOf(false) }

    val msgNoApp = stringResource(R.string.set_no_app)
    val msgCleared = stringResource(R.string.set_cleared)
    val msgExported = stringResource(R.string.set_exported)
    val msgImported = stringResource(R.string.set_imported)
    val msgImportFailed = stringResource(R.string.set_import_failed)
    val msgFileFailed = stringResource(R.string.set_file_failed)

    fun open(intent: Intent) {
        try { ctx.startActivity(intent) } catch (_: ActivityNotFoundException) { toast(msgNoApp) }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(settings.exportJson().toByteArray()) }
                }.isSuccess
            }
            snackbar.showSnackbar(if (ok) msgExported else msgFileFailed)
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(uri)!!.use { s -> s.readBytes().takeIf { it.size <= 64 * 1024 }?.decodeToString() }
                }.getOrNull()
            }
            snackbar.showSnackbar(
                when {
                    text == null -> msgFileFailed
                    settings.importJson(text) -> msgImported
                    else -> msgImportFailed
                }
            )
        }
    }

    val scroll = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.set_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.set_back))
                    }
                },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp),
        ) {
            item { SectionHeader(R.string.set_sec_appearance, first = true) }
            item { Group { ThemePicker(theme, settings::setTheme) } }

            item { SectionHeader(R.string.set_sec_detail) }
            item { Group { SwitchRow(R.string.set_pro, R.string.set_pro_body, pro, Icons.Outlined.Terminal, settings::setProMode) } }

            item { SectionHeader(R.string.set_sec_protection) }
            item {
                Group {
                    SwitchRow(R.string.set_threats, R.string.set_threats_body, blockThreats, Icons.Outlined.GppGood, settings::setBlockThreats)
                    GroupRule()
                    SwitchRow(R.string.set_boot, R.string.set_boot_body, boot, Icons.Outlined.RestartAlt, settings::setAutoStartOnBoot)
                    GroupRule()
                    LinkRow(
                        title = stringResource(R.string.set_always_on),
                        body = stringResource(R.string.set_always_on_body),
                        external = true,
                        icon = Icons.Outlined.VpnLock,
                    ) { open(Intent(Settings.ACTION_VPN_SETTINGS)) }
                    GroupRule()
                    LinkRow(
                        title = stringResource(R.string.set_battery),
                        body = stringResource(if (batteryExempt) R.string.set_battery_off else R.string.set_battery_on),
                        external = true,
                        icon = if (batteryExempt) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatterySaver,
                    ) { open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }
            }

            item { SectionHeader(R.string.set_sec_dns) }
            item {
                val preset = DnsPresets.presetFor(dns)
                Group {
                    LinkRow(
                        title = stringResource(R.string.set_dns),
                        body = "${preset?.name ?: stringResource(R.string.set_dns_custom_label)}  ·  $dns",
                        icon = Icons.Outlined.Dns,
                    ) { showDns = true }
                }
            }

            item { SectionHeader(R.string.set_sec_data) }
            item {
                Group {
                    LinkRow(stringResource(R.string.set_clear), stringResource(R.string.set_clear_body), icon = Icons.Outlined.DeleteSweep) { showClear = true }
                    GroupRule()
                    LinkRow(stringResource(R.string.set_export), stringResource(R.string.set_export_body), icon = Icons.Outlined.FileUpload) {
                        runCatching { exportLauncher.launch("murmur-settings.json") }.onFailure { toast(msgNoApp) }
                    }
                    GroupRule()
                    LinkRow(stringResource(R.string.set_import), stringResource(R.string.set_import_body), icon = Icons.Outlined.FileDownload) {
                        runCatching { importLauncher.launch(arrayOf("application/json", "text/plain")) }.onFailure { toast(msgNoApp) }
                    }
                }
            }

            item { SectionHeader(R.string.set_sec_about) }
            item {
                AboutBlock(
                    onWebsite = { open(Intent(Intent.ACTION_VIEW, Uri.parse(MurmurLinks.SITE))) },
                    onPrivacy = { open(Intent(Intent.ACTION_VIEW, Uri.parse(MurmurLinks.PRIVACY_POLICY))) },
                )
            }
            item {
                Group(Modifier.padding(top = 12.dp)) {
                    LinkRow(stringResource(R.string.set_disclosure), null, icon = Icons.Outlined.PrivacyTip) { showDisclosure = true }
                    GroupRule()
                    LinkRow(stringResource(R.string.set_licenses), null, icon = Icons.Outlined.Description, onClick = onOpenLicenses)
                    GroupRule()
                    LinkRow(stringResource(R.string.set_source), stringResource(R.string.set_source_body), external = true, icon = Icons.Outlined.Code) {
                        open(Intent(Intent.ACTION_VIEW, Uri.parse(MurmurLinks.SOURCE)))
                    }
                }
            }
            item { DigiInnSignature(Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 8.dp)) }
        }
    }

    if (showDns) {
        DnsDialog(
            current = dns,
            onDismiss = { showDns = false },
            onSave = { settings.setDnsServer(it); showDns = false },
        )
    }
    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text(stringResource(R.string.set_clear_confirm_title)) },
            text = { Text(stringResource(R.string.set_clear_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClear = false
                        container.connections.clear()
                        scope.launch {
                            withContext(Dispatchers.IO) { File(ctx.cacheDir, "exports").deleteRecursively() }
                            snackbar.showSnackbar(msgCleared)
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.set_clear_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClear = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.set_cancel))
                }
            },
        )
    }
    if (showDisclosure) {
        // Re-reading the disclosure here is informational: accepting just records it.
        VpnDisclosureDialog(
            onAccept = { settings.setVpnDisclosureAccepted(true); showDisclosure = false },
            onDecline = { showDisclosure = false },
        )
    }
}

private fun isBatteryExempt(ctx: Context): Boolean =
    (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(ctx.packageName) == true

@Composable
internal fun rowColors() = ListItemDefaults.colors(
    containerColor = Color.Transparent,
    supportingColor = MaterialTheme.signals.inkMuted,
    leadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingIconColor = MaterialTheme.signals.inkMuted,
)

@Composable
internal fun SectionHeader(title: Int, first: Boolean = false) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .padding(start = 28.dp, end = 16.dp, top = if (first) 8.dp else 28.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** A Material settings group: one tonal container, rows separated by inset hairlines. */
@Composable
private fun Group(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun GroupRule() = HorizontalDivider(color = MaterialTheme.signals.rule, modifier = Modifier.padding(start = 56.dp, end = 16.dp))

@Composable
private fun SwitchRow(title: Int, body: Int, checked: Boolean, icon: ImageVector, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(stringResource(body)) },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = rowColors(),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
internal fun LinkRow(title: String, body: String?, external: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val externalLabel = stringResource(R.string.set_opens_external)
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = body?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        trailingContent = {
            Icon(
                if (external) Icons.AutoMirrored.Outlined.OpenInNew else Icons.Outlined.ChevronRight,
                contentDescription = if (external) externalLabel else null,
            )
        },
        colors = rowColors(),
        modifier = Modifier.heightIn(min = 56.dp).clickable(onClick = onClick, role = Role.Button),
    )
}

/**
 * About: who makes Murmur. The DigiInn360 logo, the product line, version and the two links
 * people actually look for (website, privacy policy).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutBlock(onWebsite: () -> Unit, onPrivacy: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DigiInnMark(48.dp)
                Column(Modifier.padding(start = 14.dp).semantics(mergeDescendants = true) {}) {
                    Text(
                        stringResource(R.string.set_about_product),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        stringResource(R.string.set_about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.signals.inkMuted,
                    )
                }
            }
            Text(
                stringResource(R.string.set_about_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 16.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 16.dp),
            ) {
                OutlinedButton(
                    onClick = onWebsite,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.set_website), modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = onPrivacy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.PrivacyTip, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.set_privacy), modifier = Modifier.padding(start = 8.dp))
                }
            }
            HorizontalDivider(color = MaterialTheme.signals.rule, modifier = Modifier.padding(top = 20.dp, bottom = 16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                DigiInnLogo(24.dp)
                Text(
                    stringResource(R.string.set_about_engineered),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.signals.inkMuted,
                    modifier = Modifier.padding(start = 12.dp).weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThemePicker(current: String, onPick: (String) -> Unit) {
    val options = listOf(
        "dark" to R.string.set_theme_dark,
        "light" to R.string.set_theme_light,
    )
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            Icon(Icons.Outlined.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.set_theme),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 16.dp),
            )
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (key, label) ->
                SegmentedButton(
                    selected = current == key,
                    onClick = { onPick(key) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size, MaterialTheme.shapes.small),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                        activeBorderColor = MaterialTheme.colorScheme.outline,
                        inactiveBorderColor = MaterialTheme.colorScheme.outline,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(label), maxLines = 1) }
            }
        }
    }
}

@Composable
private fun DnsDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val isPreset = DnsPresets.presetFor(current) != null
    var choice by rememberSaveable { mutableStateOf(if (isPreset) current else "custom") }
    var custom by rememberSaveable { mutableStateOf(if (isPreset) "" else current) }
    var touched by rememberSaveable { mutableStateOf(false) }
    val customValid = DnsPresets.isValidIp(custom)
    val canSave = choice != "custom" || customValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.set_dns_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.set_dns_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.signals.inkMuted,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                DnsOptions(
                    choice = choice,
                    onChoice = { choice = it },
                    custom = custom,
                    onCustom = { custom = it.filter { c -> c.isDigit() || c == '.' }.take(15); touched = true },
                    showError = touched && custom.isNotEmpty() && !customValid,
                    onSubmit = { if (canSave) onSave(if (choice == "custom") custom.trim() else choice) },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(if (choice == "custom") custom.trim() else choice) },
                enabled = canSave,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.set_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.set_cancel)) }
        },
    )
}
