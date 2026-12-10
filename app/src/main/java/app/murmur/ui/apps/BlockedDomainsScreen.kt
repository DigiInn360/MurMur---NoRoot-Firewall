package app.murmur.ui.apps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.rules.DomainPatterns
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals
import kotlinx.coroutines.launch

/**
 * Global domain blocklist: add exact hosts or *.wildcards, paste whole lists, remove with Undo.
 * Lives inside the Apps tab (local state navigation) and is reached from its top bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedDomainsScreen(onBack: () -> Unit) {
    val rules = MurmurApp.container.rulesStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val domains by rules.blockedDomains.collectAsState()

    var input by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var showPaste by rememberSaveable { mutableStateOf(false) }

    val sorted = remember(domains) {
        // Group a site with its wildcard: sort by the registrable-looking suffix, wildcard first.
        domains.sortedWith(compareBy<String>({ DomainPatterns.suffixOf(it).split('.').reversed().joinToString(".") }, { !DomainPatterns.isWildcard(it) }))
    }
    val shown = remember(sorted, filter) {
        val f = filter.trim().lowercase()
        if (f.isEmpty()) sorted else sorted.filter { it.contains(f) }
    }

    val invalidMsg = stringResource(R.string.domains_add_invalid)
    val existsMsg = stringResource(R.string.domains_add_exists)
    fun add() {
        val rule = DomainPatterns.normalize(input)
        when {
            rule == null -> error = invalidMsg
            rule in domains -> error = existsMsg
            else -> { rules.setDomainBlocked(rule, true); input = ""; error = null }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.apps_back))
                    }
                },
                title = { Text(stringResource(R.string.domains_title)) },
                actions = {
                    if (domains.size > 8) {
                        IconButton(onClick = { filtering = !filtering; if (!filtering) filter = "" }) {
                            Icon(Icons.Outlined.FilterList, stringResource(R.string.domains_filter))
                        }
                    }
                    IconButton(onClick = { showPaste = true }) {
                        Icon(Icons.Outlined.ContentPaste, stringResource(R.string.domains_paste_list))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; error = null },
                    label = { Text(stringResource(R.string.domains_add_field)) },
                    placeholder = { Text(stringResource(R.string.domains_add_hint)) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = { Text(error ?: stringResource(R.string.domains_add_help)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { add() }),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { add() },
                    enabled = input.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.domains_add)) }
            }
            if (filtering) {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.domains_filter)) },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (domains.isNotEmpty()) {
                Text(
                    pluralStringResource(R.plurals.domains_count, domains.size, domains.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.signals.inkMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            HorizontalDivider(color = MaterialTheme.signals.rule)
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (domains.isEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.domains_empty),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.signals.inkMuted,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                items(shown, key = { it }) { rule ->
                    DomainRow(rule) {
                        rules.setDomainBlocked(rule, false)
                        scope.showUndo(
                            snackbar,
                            context.getString(R.string.domains_removed_snack, rule),
                            context.getString(R.string.apps_undo),
                        ) { rules.setDomainBlocked(rule, true) }
                    }
                }
            }
        }
    }

    if (showPaste) {
        PasteListDialog(
            onDismiss = { showPaste = false },
            onAdd = { text ->
                val r = rules.importDomains(text)
                showPaste = false
                scope.launch {
                    snackbar.showSnackbar(context.getString(R.string.domains_import_result, r.added, r.alreadyBlocked, r.invalid))
                }
            },
        )
    }
}

@Composable
private fun DomainRow(rule: String, onRemove: () -> Unit) {
    val wildcard = DomainPatterns.isWildcard(rule)
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(rule, style = BoardText.destination, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(if (wildcard) R.string.domains_wildcard_sub else R.string.domains_exact_sub),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.signals.inkMuted,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Outlined.Delete, stringResource(R.string.domains_remove, rule))
            }
        }
        HorizontalDivider(color = MaterialTheme.signals.rule, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun PasteListDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.domains_paste_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.domains_paste_body), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.domains_paste_field)) },
                    minLines = 4,
                    maxLines = 8,
                    textStyle = BoardText.data,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { clipboard.getText()?.text?.let { text = it } }) {
                    Text(stringResource(R.string.apps_paste))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onAdd(text) }) {
                Text(stringResource(R.string.domains_paste_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.apps_cancel)) } },
    )
}
