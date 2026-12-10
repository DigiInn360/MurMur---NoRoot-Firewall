package app.murmur

import android.content.Context
import app.murmur.core.apps.PackageAppDirectory
import app.murmur.core.model.AppDirectory
import app.murmur.core.model.AppSettings
import app.murmur.core.model.ConnectionStore
import app.murmur.core.model.FirewallRules
import app.murmur.core.model.PacketSink
import app.murmur.core.model.ThreatIntel
import app.murmur.core.pcap.PcapRecorder
import app.murmur.core.rules.RulesStore
import app.murmur.core.settings.SettingsStore
import app.murmur.core.threat.ThreatIntelStore
import app.murmur.core.vpn.LiveConnectionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers

/**
 * Manual service locator. Concrete types are exposed so owning areas can reach their
 * own extra API; other areas should use the interface-typed properties.
 */
class AppContainer(val context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settingsStore = SettingsStore(context, appScope)
    val rulesStore = RulesStore(context, appScope)
    val appDirectoryImpl = PackageAppDirectory(context)
    val threatStore = ThreatIntelStore(context, appScope)
    val pcapRecorder = PcapRecorder(context)
    val liveStore = LiveConnectionStore()

    val settings: AppSettings get() = settingsStore
    val rules: FirewallRules get() = rulesStore
    val apps: AppDirectory get() = appDirectoryImpl
    val threats: ThreatIntel get() = threatStore
    val packetSink: PacketSink get() = pcapRecorder
    val connections: ConnectionStore get() = liveStore
}
