package app.murmur.core.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.murmur.MainActivity
import app.murmur.MurmurApp
import app.murmur.R
import app.murmur.core.model.CapturePhase
import app.murmur.core.model.CaptureState
import app.murmur.core.net.OwnerResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Local VPN that routes every app's traffic (except Murmur's own) through [CaptureEngine].
 * Start/stop via [CaptureControl]. All blocking work runs on a single serial background
 * dispatcher so start/stop requests can never interleave.
 */
class MurmurVpnService : VpnService() {

    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.IO.limitedParallelism(1)

    private var engine: CaptureEngine? = null
    private var tun: ParcelFileDescriptor? = null
    private var sessionJobs: Job? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetwork: Network? = null
    private var wantRunning = false

    private val container get() = MurmurApp.container
    private val store get() = container.liveStore

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return when (intent?.action) {
            CaptureControl.ACTION_STOP -> {
                stopCapture(null)
                START_NOT_STICKY
            }
            else -> { // ACTION_START, always-on VPN ("android.net.VpnService"), or sticky restart (null)
                promoteToForeground()
                startCapture()
                START_STICKY
            }
        }
    }

    override fun onRevoke() {
        Log.i(TAG, "VPN revoked (another VPN started or the user turned it off)")
        stopCapture(null)
    }

    override fun onDestroy() {
        wantRunning = false
        val e = engine; val t = tun
        engine = null; tun = null
        unregisterNetworkCallback()
        sessionJobs?.cancel()
        if (e != null || t != null) {
            // Finish teardown off the main thread; the process stays alive briefly for it.
            container.appScope.launch(serial) { teardown(e, t) }
        }
        store.updateState { if (it.phase == CapturePhase.ERROR) it else it.copy(phase = CapturePhase.STOPPED) }
        main.cancel()
        refreshTile()
        super.onDestroy()
    }

    // ---- start / stop ----------------------------------------------------------------------

    private fun startCapture() {
        if (wantRunning) return
        wantRunning = true
        store.updateState { CaptureState(phase = CapturePhase.STARTING) }
        refreshTile()
        main.launch {
            val error = withContext(serial) { establishAndRun() }
            if (error != null) {
                Log.w(TAG, "start failed: $error")
                wantRunning = false
                store.updateState { CaptureState(phase = CapturePhase.ERROR, error = error) }
                finish()
            } else if (!wantRunning) {
                // A stop arrived while we were starting.
                stopCapture(null)
            } else {
                store.updateState { it.copy(phase = CapturePhase.RUNNING, startedAt = System.currentTimeMillis(), error = null) }
                startSessionJobs()
                registerNetworkCallback()
                refreshTile()
            }
        }
    }

    /** Runs on [serial]. Returns an error message or null on success. */
    private fun establishAndRun(): String? {
        if (prepare(this) != null) return getString(R.string.engine_error_no_consent)
        val c = container
        val pfd = try {
            buildTun()
        } catch (e: Exception) {
            Log.e(TAG, "establish failed", e)
            null
        } ?: return getString(R.string.engine_error_establish)
        return try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val seen = SeenApps.get(this, c.appScope)
            val eng = CaptureEngine(
                service = this,
                tun = pfd,
                store = store,
                apps = c.apps,
                policy = Policy(c.rules, c.threats, c.settings, seen),
                sink = c.packetSink,
                owners = OwnerResolver(cm),
                options = EngineOptions.get(this),
                mtu = MTU,
                upstreamDns = c.settings.dnsServer.value,
                onFatal = { msg -> main.launch { stopCapture(msg) } },
            )
            store.setAppTraffic(emptyList())
            eng.start()
            tun = pfd
            engine = eng
            null
        } catch (e: Exception) {
            Log.e(TAG, "engine start failed", e)
            runCatching { pfd.close() }
            e.message ?: e.javaClass.simpleName
        }
    }

    private fun buildTun(): ParcelFileDescriptor? {
        val b = Builder()
            .setSession(getString(R.string.engine_session_name))
            .setMtu(MTU)
            .addAddress(CaptureEngine.TUN_ADDR4, 32)
            .addAddress(CaptureEngine.TUN_ADDR6, 128)
            .addRoute("0.0.0.0", 0)
            .addRoute("::", 0)
            .addDnsServer(CaptureEngine.FAKE_DNS4)
            .addDnsServer(CaptureEngine.FAKE_DNS6)
            .setConfigureIntent(openAppIntent())
        try {
            b.addDisallowedApplication(packageName)
        } catch (e: Exception) {
            Log.w(TAG, "could not exclude own package", e)
        }
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false) // follow the underlying network's metering
        return b.establish()
    }

    /** Stops capture. [error] non-null ends in ERROR phase (e.g. the TUN died). */
    private fun stopCapture(error: String?) {
        val wasRunning = wantRunning || engine != null
        wantRunning = false
        val e = engine; val t = tun
        engine = null; tun = null
        sessionJobs?.cancel(); sessionJobs = null
        unregisterNetworkCallback()
        if (!wasRunning && e == null) { finish(); return }
        store.updateState { it.copy(phase = CapturePhase.STOPPING) }
        refreshTile()
        main.launch {
            withContext(serial) { teardown(e, t) }
            store.updateState {
                if (error != null) it.copy(phase = CapturePhase.ERROR, error = error)
                else it.copy(phase = CapturePhase.STOPPED, error = null)
            }
            finish()
        }
    }

    private fun teardown(e: CaptureEngine?, t: ParcelFileDescriptor?) {
        try { e?.stop() } catch (x: Exception) { Log.w(TAG, "engine stop", x) }
        try { t?.close() } catch (x: Exception) { Log.w(TAG, "tun close", x) }
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        refreshTile()
        stopSelf()
    }

    // ---- session observers -------------------------------------------------------------------

    private fun startSessionJobs() {
        sessionJobs?.cancel()
        val job = SupervisorJob()
        sessionJobs = job
        val scope = CoroutineScope(main.coroutineContext + job)
        val c = container

        // Live notification counters, at most every 2 s.
        scope.launch {
            store.state.collect { s ->
                if (s.phase == CapturePhase.RUNNING) notify(buildNotification(s))
                delay(2000)
            }
        }
        // Rule / threat-setting edits re-check live flows.
        scope.launch {
            combine(c.rules.blockedApps, c.rules.blockedDomains, c.rules.lockdown, c.settings.blockThreats, c.rulesStore.epoch) { a, d, l, t, e -> listOf(a, d, l, t, e) }
                .drop(1)
                .collect { engine?.onRulesChanged() }
        }
        // Newly installed internet apps while lockdown holds them: tell the user where to allow them.
        scope.launch {
            c.appDirectoryImpl.newInternetApps.collect { app ->
                if (c.rulesStore.isHeldByLockdown(app.packageName)) notifyNewApp(app.label, app.packageName)
            }
        }
        // Unblocking an app counts as allowing it under lockdown.
        scope.launch {
            val seen = SeenApps.get(this@MurmurVpnService, c.appScope)
            var prev = c.rules.blockedApps.value
            c.rules.blockedApps.collect { now ->
                (prev - now).forEach { seen.add(it) }
                prev = now
            }
        }
        // Upstream resolver changes apply without restarting.
        scope.launch {
            c.settings.dnsServer.map { it }.distinctUntilChanged().drop(1).collect { engine?.setUpstreamDns(it) }
        }
    }

    // ---- network changes ---------------------------------------------------------------------

    private fun registerNetworkCallback() {
        if (netCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                main.launch {
                    runCatching { setUnderlyingNetworks(arrayOf(network)) }
                    val prev = lastNetwork
                    lastNetwork = network
                    if (prev != null && prev != network) engine?.onNetworkChanged()
                }
            }

            override fun onLost(network: Network) {
                main.launch {
                    if (lastNetwork == network) runCatching { setUnderlyingNetworks(null) }
                }
            }
        }
        try {
            // Murmur is excluded from its own VPN, so its default network is the real one.
            cm.registerDefaultNetworkCallback(cb)
            netCallback = cb
        } catch (e: Exception) {
            Log.w(TAG, "network callback unavailable", e)
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = netCallback ?: return
        netCallback = null
        lastNetwork = null
        runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
    }

    // ---- notification ------------------------------------------------------------------------

    private fun promoteToForeground() {
        ensureChannel()
        val n = buildNotification(store.state.value)
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, n,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
            )
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, getString(R.string.engine_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
            description = getString(R.string.engine_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(s: CaptureState): Notification {
        val running = s.phase == CapturePhase.RUNNING
        val text = if (running) {
            getString(R.string.engine_notif_counters, formatBytes(s.bytesSent), formatBytes(s.bytesRecv), s.connections, s.blocked)
        } else getString(R.string.engine_notif_starting)
        val expanded = if (running) {
            getString(
                R.string.engine_notif_expanded,
                s.connections, s.blocked, formatBytes(s.bytesSent), formatBytes(s.bytesRecv),
            )
        } else text
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MurmurVpnService::class.java).setAction(CaptureControl.ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile)
            // DigiInn360 red: the brand colour is also Murmur's "cancelled" signal, i.e. protection acting.
            .setColor(BRAND_RED)
            .setContentTitle(getString(R.string.engine_notif_title))
            .setContentText(text)
            .setSubText(getString(R.string.engine_notif_subtext))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(expanded)
                    .setSummaryText(getString(R.string.engine_notif_subtext))
            )
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(running && s.startedAt != null)
            .setUsesChronometer(running && s.startedAt != null)
            .setWhen(s.startedAt ?: System.currentTimeMillis())
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.engine_notif_stop), stop)
            .build()
    }

    private fun notifyNewApp(label: String, pkg: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_NEW_APPS) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_NEW_APPS, getString(R.string.engine_channel_new_apps), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val n = NotificationCompat.Builder(this, CHANNEL_NEW_APPS)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(getString(R.string.engine_new_app_title, label))
            .setContentText(getString(R.string.engine_new_app_text))
            .setColor(BRAND_RED)
            .setSubText(getString(R.string.engine_notif_subtext))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build()
        try { nm.notify(pkg.hashCode(), n) } catch (_: SecurityException) {}
    }

    private fun notify(n: Notification) {
        try {
            getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, n)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS denied: the foreground notification still exists, just not updated.
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun refreshTile() = requestTileRefresh(this)

    companion object {
        private const val TAG = "MurmurVpn"
        private const val CHANNEL_ID = "capture"
        private const val CHANNEL_NEW_APPS = "new_apps"
        private const val NOTIF_ID = 0x4D55
        /** DigiInn360 brand red (#DB000A), used as the notification accent. */
        private const val BRAND_RED = 0xFFDB000A.toInt()
        /** Large virtual MTU: fewer, bigger segments on the local link; the real network is unaffected. */
        const val MTU = 9000

        internal fun requestTileRefresh(context: Context) {
            try {
                TileService.requestListeningState(context, ComponentName(context, CaptureTileService::class.java))
            } catch (_: Exception) {}
        }

        internal fun formatBytes(b: Long): String {
            if (b < 1024) return "$b B"
            val units = arrayOf("KB", "MB", "GB", "TB")
            var v = b / 1024.0
            var i = 0
            while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
            return String.format(Locale.getDefault(), if (v < 10) "%.1f %s" else "%.0f %s", v, units[i])
        }
    }
}
