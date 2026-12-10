package app.murmur.core.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import app.murmur.MurmurApp

/** Restarts capture after boot when the user opted in and VPN consent is still granted. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        val settings = MurmurApp.container.settings
        if (!settings.autoStartOnBoot.value || !settings.onboarded.value) return
        if (VpnService.prepare(context) != null) {
            Log.i(TAG, "auto-start skipped: VPN consent not granted")
            return
        }
        try {
            CaptureControl.start(context)
        } catch (e: Exception) {
            Log.w(TAG, "auto-start failed", e)
        }
    }

    companion object { private const val TAG = "MurmurBoot" }
}
