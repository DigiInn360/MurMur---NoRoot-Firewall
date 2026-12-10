package app.murmur.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.murmur.R
import app.murmur.ui.theme.signals

private const val OFL = "https://openfontlicense.org/open-font-license-official-text/"
private const val APACHE = "https://www.apache.org/licenses/LICENSE-2.0"

private data class Component(val name: String, val by: String, val license: String, val url: String)

private val components = listOf(
    Component("Murmur (this app)", "DigiInn360", "Apache License 2.0", "https://github.com/DigiInn360/MurMur---NoRoot-Firewall"),
    Component("Barlow and Barlow Condensed", "Jeremy Tribby", "SIL Open Font License 1.1", OFL),
    Component("JetBrains Mono", "JetBrains", "SIL Open Font License 1.1", OFL),
    Component("AndroidX: Jetpack Compose, Material 3, Navigation, Lifecycle, Activity, Core, DataStore", "The Android Open Source Project", "Apache License 2.0", APACHE),
    Component("Material Icons", "Google", "Apache License 2.0", APACHE),
    Component("Kotlin standard library, kotlinx.coroutines, kotlinx.serialization", "JetBrains", "Apache License 2.0", APACHE),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LicensesScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.lic_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.set_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 24.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.lic_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.signals.inkMuted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(components, key = { it.name }) { c ->
                LinkRow(title = c.name, body = "${c.by}  ·  ${c.license}", external = true) {
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.url)))
                    } catch (_: ActivityNotFoundException) { }
                }
            }
            item { SectionHeader(R.string.lic_ack_title) }
            item {
                Text(
                    stringResource(R.string.lic_ack),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}
