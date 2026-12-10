package app.murmur.core.vpn

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import app.murmur.MainActivity
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.model.CapturePhase
import app.murmur.core.model.CaptureState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Quick Settings tile: shows capture state and toggles it. Opens the app when VPN consent is missing. */
class CaptureTileService : TileService() {

    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        super.onStartListening()
        scope?.cancel()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        s.launch { MurmurApp.container.liveStore.state.collect { render(it) } }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        val phase = MurmurApp.container.liveStore.state.value.phase
        val action = {
            when (phase) {
                CapturePhase.RUNNING, CapturePhase.STARTING -> CaptureControl.stop(this)
                CapturePhase.STOPPING -> Unit
                CapturePhase.STOPPED, CapturePhase.ERROR -> {
                    val needsConsent = VpnService.prepare(this) != null
                    if (needsConsent || !MurmurApp.container.settings.onboarded.value) openApp()
                    else try {
                        CaptureControl.start(this)
                    } catch (e: Exception) {
                        Log.w(TAG, "could not start from tile", e)
                        openApp()
                    }
                }
            }
        }
        if (isLocked) unlockAndRun { action() } else action()
    }

    private fun render(s: CaptureState) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.engine_tile_label)
        tile.state = when (s.phase) {
            CapturePhase.RUNNING, CapturePhase.STARTING -> Tile.STATE_ACTIVE
            CapturePhase.STOPPING -> Tile.STATE_UNAVAILABLE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = getString(
                when (s.phase) {
                    CapturePhase.RUNNING -> R.string.engine_tile_running
                    CapturePhase.STARTING -> R.string.engine_tile_starting
                    else -> R.string.engine_tile_stopped
                },
            )
        }
        tile.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object { private const val TAG = "MurmurTile" }
}
