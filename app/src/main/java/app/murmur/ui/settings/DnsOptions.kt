package app.murmur.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.murmur.R
import app.murmur.core.settings.DnsPresets
import app.murmur.ui.theme.BoardText
import app.murmur.ui.theme.signals

@Composable
internal fun DnsOptions(
    choice: String,
    onChoice: (String) -> Unit,
    custom: String,
    onCustom: (String) -> Unit,
    showError: Boolean,
    onSubmit: () -> Unit,
) {
    Column(Modifier.selectableGroup()) {
        DnsPresets.ALL.forEach { p ->
            DnsOption(
                title = p.name,
                detail = p.ip,
                note = p.note,
                selected = choice == p.ip,
                onClick = { onChoice(p.ip) },
            )
        }
        DnsOption(
            title = stringResource(R.string.set_dns_custom_label),
            detail = null,
            note = null,
            selected = choice == "custom",
            onClick = { onChoice("custom") },
        )
    }
    if (choice == "custom") {
        OutlinedTextField(
            value = custom,
            onValueChange = onCustom,
            label = { Text(stringResource(R.string.set_dns_custom_field)) },
            supportingText = {
                Text(stringResource(if (showError) R.string.set_dns_custom_error else R.string.set_dns_custom_help))
            },
            isError = showError,
            singleLine = true,
            textStyle = BoardText.data.copy(fontSize = MaterialTheme.typography.bodyLarge.fontSize),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

@Composable
private fun DnsOption(title: String, detail: String?, note: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            if (detail != null || note != null) {
                Text(
                    listOfNotNull(detail, note).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.signals.inkMuted,
                )
            }
        }
    }
}
