package app.murmur.core.vpn

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import app.murmur.core.model.AppSettings
import app.murmur.core.model.BlockReason
import app.murmur.core.model.FirewallRules
import app.murmur.core.model.ThreatIntel
import app.murmur.core.model.ThreatMatch
import app.murmur.core.rules.RulesStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Outcome of evaluating a flow against the firewall and threat lists. */
internal class Decision(val reason: BlockReason?, val threat: ThreatMatch?) {
    val blocked: Boolean get() = reason != null
    companion object { val ALLOW = Decision(null, null) }
}

/**
 * Packet-path firewall: user rules first, then threat lists (when enabled), then lockdown.
 * Every call reads current StateFlow values, so rule edits apply to the next flow immediately.
 */
internal class Policy(
    private val rules: FirewallRules,
    private val threats: ThreatIntel,
    private val settings: AppSettings,
    private val seen: SeenApps,
) {
    fun evaluate(packageName: String?, uid: Int, domain: String?, ip: String?): Decision {
        val threat = safeThreat(domain, ip)
        if (rules is RulesStore) {
            // The firewall owns app rules (incl. timed / network / screen-off modes), lockdown and domain patterns.
            val r = try { rules.blockReason(packageName, domain) } catch (e: Exception) { Log.w(TAG, "rule lookup failed", e); null }
            if (r != null) return Decision(r, threat)
            if (threat != null && settings.blockThreats.value) return Decision(BlockReason.THREAT, threat)
            return if (threat == null) Decision.ALLOW else Decision(null, threat)
        }
        // Fallback for any other FirewallRules implementation: interface checks + our own seen-apps lockdown.
        if (packageName != null && safe { rules.isAppBlocked(packageName) }) return Decision(BlockReason.APP_RULE, threat)
        if (domain != null && safe { rules.isDomainBlocked(domain) }) return Decision(BlockReason.DOMAIN_RULE, threat)
        if (threat != null && settings.blockThreats.value) return Decision(BlockReason.THREAT, threat)
        if (isOrdinaryApp(packageName, uid)) {
            if (rules.lockdown.value) {
                if (!seen.contains(packageName!!)) return Decision(BlockReason.LOCKDOWN, threat)
            } else {
                seen.add(packageName!!)
            }
        }
        return if (threat == null) Decision.ALLOW else Decision(null, threat)
    }

    private fun safeThreat(domain: String?, ip: String?): ThreatMatch? = try {
        domain?.let { threats.matchDomain(it) } ?: ip?.let { threats.matchIp(it) }
    } catch (e: Exception) {
        Log.w(TAG, "threat lookup failed", e); null
    }

    private inline fun safe(f: () -> Boolean): Boolean = try { f() } catch (e: Exception) { Log.w(TAG, "rule lookup failed", e); false }

    /** Lockdown applies to installed apps only; system identities (uid < 10000, "uid:" rows) are never held. */
    private fun isOrdinaryApp(pkg: String?, uid: Int): Boolean =
        pkg != null && !pkg.startsWith("uid:") && uid >= 0 && uid % 100_000 >= 10_000

    companion object { private const val TAG = "MurmurPolicy" }
}

/**
 * Packages seen while lockdown was off (or explicitly allowed later). Lockdown holds any app not
 * in this set. Persisted as one package per line in files/engine_seen_packages.txt.
 */
class SeenApps private constructor(private val file: File, private val scope: CoroutineScope) {
    private val lock = Any()
    private val set = HashSet<String>()
    private val _packages = MutableStateFlow<Set<String>>(emptySet())
    /** Observable copy for UI ("apps allowed under lockdown"). */
    val packages: StateFlow<Set<String>> = _packages.asStateFlow()
    @Volatile private var saveQueued = false

    init {
        try {
            if (file.exists()) file.readLines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { set.add(it) }
        } catch (e: Exception) {
            Log.w(TAG, "could not read ${file.name}", e)
        }
        _packages.value = set.toSet()
    }

    fun contains(pkg: String): Boolean = synchronized(lock) { pkg in set }

    /** Marks [pkg] as known/allowed for lockdown. Cheap when already present. */
    fun add(pkg: String) {
        synchronized(lock) { if (!set.add(pkg)) return }
        changed()
    }

    fun remove(pkg: String) {
        synchronized(lock) { if (!set.remove(pkg)) return }
        changed()
    }

    private fun changed() {
        _packages.value = synchronized(lock) { set.toSet() }
        if (saveQueued) return
        saveQueued = true
        scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(500) // coalesce bursts
            saveQueued = false
            val lines = synchronized(lock) { set.sorted() }
            try {
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(lines.joinToString("\n"))
                if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            } catch (e: Exception) {
                Log.w(TAG, "could not save ${file.name}", e)
            }
        }
    }

    companion object {
        private const val TAG = "MurmurSeenApps"
        @Volatile private var instance: SeenApps? = null

        fun get(context: Context, scope: CoroutineScope): SeenApps =
            instance ?: synchronized(this) {
                instance ?: SeenApps(File(context.applicationContext.filesDir, "engine_seen_packages.txt"), scope).also { instance = it }
            }
    }
}

/** Engine-only preferences that are not part of the shared [AppSettings] contract. */
class EngineOptions private constructor(private val prefs: SharedPreferences) {
    private val _nxdomain = MutableStateFlow(prefs.getBoolean(K_NXDOMAIN, false))
    /** Blocked DNS queries: false = answer 0.0.0.0 / :: (fast fail, default), true = NXDOMAIN for everything. */
    val blockWithNxdomain: StateFlow<Boolean> = _nxdomain.asStateFlow()

    fun setBlockWithNxdomain(v: Boolean) {
        _nxdomain.value = v
        prefs.edit().putBoolean(K_NXDOMAIN, v).apply()
    }

    companion object {
        private const val K_NXDOMAIN = "dns_block_nxdomain"
        @Volatile private var instance: EngineOptions? = null
        fun get(context: Context): EngineOptions = instance ?: synchronized(this) {
            instance ?: EngineOptions(context.applicationContext.getSharedPreferences("murmur_engine", Context.MODE_PRIVATE)).also { instance = it }
        }
    }
}
