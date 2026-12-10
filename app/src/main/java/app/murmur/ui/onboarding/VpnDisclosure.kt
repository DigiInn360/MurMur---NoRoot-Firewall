package app.murmur.ui.onboarding

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.murmur.R
import app.murmur.core.settings.MurmurLinks
import app.murmur.ui.theme.signals

/**
 * Google Play VpnService "prominent disclosure" body. Shown in onboarding (last step, directly
 * before the system VPN consent dialog) and reusable from anywhere else that starts capture.
 */
@Composable
fun VpnDisclosureContent(modifier: Modifier = Modifier) {
    val s = MaterialTheme.signals
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(
            stringResource(R.string.vpn_disclosure_intro),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        DisclosurePoint(Icons.Outlined.PhoneAndroid, R.string.vpn_disclosure_vpn_h, R.string.vpn_disclosure_vpn)
        DisclosurePoint(Icons.Outlined.VisibilityOff, R.string.vpn_disclosure_leave_h, R.string.vpn_disclosure_leave)
        DisclosurePoint(Icons.Outlined.DeleteOutline, R.string.vpn_disclosure_data_h, R.string.vpn_disclosure_data)
        DisclosurePoint(Icons.Outlined.Lock, R.string.vpn_disclosure_tls_h, R.string.vpn_disclosure_tls)
        Text(
            stringResource(R.string.vpn_disclosure_next),
            style = MaterialTheme.typography.bodyMedium,
            color = s.inkMuted,
        )
    }
}

@Composable
private fun DisclosurePoint(icon: ImageVector, title: Int, body: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 2.dp).size(24.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.signals.inkMuted,
            )
        }
    }
}

/** Link to the full policy, opened in the browser. */
@Composable
fun PrivacyPolicyLink(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    TextButton(
        onClick = {
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MurmurLinks.PRIVACY_POLICY)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        modifier = modifier.heightIn(min = 48.dp),
    ) { Text(stringResource(R.string.vpn_disclosure_policy)) }
}

/**
 * Dialog form of the disclosure for any entry point that would show the system VPN dialog
 * while `SettingsStore.vpnDisclosureAccepted` is false (e.g. Start on the board after the user
 * chose "Not now" in onboarding). Call `settingsStore.setVpnDisclosureAccepted(true)` and then
 * start capture in [onAccept].
 */
@Composable
fun VpnDisclosureDialog(onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(stringResource(R.string.vpn_disclosure_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                VpnDisclosureContent(Modifier.fillMaxWidth())
                PrivacyPolicyLink(Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            Button(onClick = onAccept, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.vpn_disclosure_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.vpn_disclosure_decline))
            }
        },
    )
}
