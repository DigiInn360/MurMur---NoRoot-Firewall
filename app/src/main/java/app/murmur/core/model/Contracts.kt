package app.murmur.core.model

import android.graphics.drawable.Drawable
import kotlinx.coroutines.flow.StateFlow

/*
 * Shared contracts between feature areas. Each interface has ONE owning area
 * that provides the real implementation; everyone else only depends on the interface.
 * Do not change a signature without updating every caller.
 */

/** Owner: capture engine (core/vpn). Read by every UI. */
interface ConnectionStore {
    val connections: StateFlow<List<Connection>>   // newest first, capped
    val state: StateFlow<CaptureState>
    fun get(id: Long): Connection?
    fun clear()
}

/** Owner: firewall (core/rules). Consulted by the engine on every new flow. */
interface FirewallRules {
    /** Packages whose traffic is refused. */
    val blockedApps: StateFlow<Set<String>>
    /** Exact domains and "*.suffix" wildcards that are refused for every app. */
    val blockedDomains: StateFlow<Set<String>>
    /** When true, apps never seen before are blocked until the user allows them. */
    val lockdown: StateFlow<Boolean>
    fun isAppBlocked(packageName: String?): Boolean
    fun isDomainBlocked(domain: String?): Boolean
    fun setAppBlocked(packageName: String, blocked: Boolean)
    fun setDomainBlocked(domain: String, blocked: Boolean)
    fun setLockdown(enabled: Boolean)
}

/** Owner: threat detection (core/threat). Must be fast: called on the packet path. */
interface ThreatIntel {
    fun matchDomain(domain: String): ThreatMatch?
    fun matchIp(ip: String): ThreatMatch?
}

/** Owner: firewall (core/apps). */
interface AppDirectory {
    fun forUid(uid: Int): AppInfo?
    fun forPackage(packageName: String): AppInfo?
    fun icon(packageName: String): Drawable?
    /** All installed apps that request INTERNET. */
    suspend fun installed(): List<AppInfo>
}

/** Owner: pcap (core/pcap). The engine calls this for every IP packet when recording is on. */
interface PacketSink {
    val recording: StateFlow<Boolean>
    fun onPacket(packet: ByteArray, offset: Int, length: Int, timestampMicros: Long)
}

/** Owner: settings (core/settings). */
interface AppSettings {
    val proMode: StateFlow<Boolean>
    val onboarded: StateFlow<Boolean>
    val blockThreats: StateFlow<Boolean>
    val autoStartOnBoot: StateFlow<Boolean>
    /** Upstream DNS server IP used by the engine. */
    val dnsServer: StateFlow<String>
    /** "system" | "light" | "dark" */
    val theme: StateFlow<String>
    fun setProMode(v: Boolean)
    fun setOnboarded(v: Boolean)
    fun setBlockThreats(v: Boolean)
    fun setAutoStartOnBoot(v: Boolean)
    fun setDnsServer(v: String)
    fun setTheme(v: String)
}
