package app.murmur.core.vpn

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Start/stop entry points. VpnService.prepare() consent is handled by the caller (MainActivity). */
object CaptureControl {
    const val ACTION_START = "app.murmur.START"
    const val ACTION_STOP = "app.murmur.STOP"

    fun start(context: Context) {
        ContextCompat.startForegroundService(context, Intent(context, MurmurVpnService::class.java).setAction(ACTION_START))
    }

    fun stop(context: Context) {
        context.startService(Intent(context, MurmurVpnService::class.java).setAction(ACTION_STOP))
    }
}
