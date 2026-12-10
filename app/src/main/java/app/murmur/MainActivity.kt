package app.murmur

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.murmur.ui.onboarding.VpnDisclosureDialog
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import app.murmur.core.vpn.CaptureControl
import app.murmur.ui.nav.CaptureActions
import app.murmur.ui.nav.LocalCaptureActions
import app.murmur.ui.nav.MurmurNavHost
import app.murmur.ui.theme.MurmurTheme

class MainActivity : ComponentActivity() {

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) CaptureControl.start(this)
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        requestVpnAndStart()
    }

    private fun requestVpnAndStart() {
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else CaptureControl.start(this)
    }

    private var showDisclosure by mutableStateOf(false)

    /** Play policy: the prominent disclosure must be accepted before Android's VPN consent dialog. */
    private fun startCapture() {
        if (!MurmurApp.container.settingsStore.vpnDisclosureAccepted.value) { showDisclosure = true; return }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else requestVpnAndStart()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val actions = CaptureActions(start = ::startCapture, stop = { CaptureControl.stop(this) })
        setContent {
            val theme by MurmurApp.container.settings.theme.collectAsState()
            MurmurTheme(themeSetting = theme) {
                CompositionLocalProvider(LocalCaptureActions provides actions) {
                    MurmurNavHost()
                    if (showDisclosure) VpnDisclosureDialog(
                        onAccept = {
                            MurmurApp.container.settingsStore.setVpnDisclosureAccepted(true)
                            showDisclosure = false
                            startCapture()
                        },
                        onDecline = { showDisclosure = false },
                    )
                }
            }
        }
    }
}
