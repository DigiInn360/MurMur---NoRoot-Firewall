package app.murmur.core.rules

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.PowerManager
import android.util.AtomicFile
import androidx.core.content.ContextCompat
import app.murmur.core.apps.PackageAppDirectory
import app.murmur.core.model.BlockReason
import app.murmur.core.model.FirewallRules
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The firewall's rule book: per-app rules, domain rules and lockdown.
 *
 * Storage: one JSON file (`filesDir/firewall_rules.json`) written atomically via [AtomicFile],
 * debounced after each change. It is read synchronously at construction so the engine never
 * starts with an empty (fail-open) rule set.
 *
 * Threading: every mutation runs under one lock and publishes an immutable [Index] through a
 * volatile field. The packet-path reads ([isAppBlocked], [isDomainBlocked], [blockReason]) are
 * lock-free hash lookups.
 *
 * Conditional modes are enforced INSIDE [isAppBlocked], so an engine that only uses the
 * [FirewallRules] interface already honours them:
 *  - Temporary blocks expire on a timer that rebuilds the index.
 *  - Mobile/Wi-Fi rules follow the underlying (non-VPN) network via a ConnectivityManager callback.
 *  - Screen-off rules follow SCREEN_ON/SCREEN_OFF broadcasts.
 *  - Lockdown is separate: [isHeldByLockdown] is true for a package that was not installed when
 *    lockdown was switched on, until the user allows it ([AppRule.lockdownAllowed]).
 * Because these flip without a new flow appearing, an engine that caches a verdict per flow should
 * re-check open flows when [epoch] changes (or just consult [isAppBlocked] per packet / per new flow).
 */
class RulesStore(context: Context, private val scope: CoroutineScope) : FirewallRules {

    private val ctx = context.applicationContext
    private val file = AtomicFile(File(ctx.filesDir, "firewall_rules.json"))
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; prettyPrint = false }
    private val exportJson = Json { ignoreUnknownKeys = true; encodeDefaults = false; prettyPrint = true }
    private val lock = Any()

    private class Index(
        val blockedApps: Set<String>,
        val lockdownOn: Boolean,
        val baseline: Set<String>,
        val lockdownAllowed: Set<String>,
        val exact: Set<String>,
        val suffixes: Set<String>,
    )

    private val _state = MutableStateFlow(load())
    /** Full rule book (UI reads this for per-app modes and notes). */
    val state: StateFlow<RulesFile> = _state.asStateFlow()

    private val _appRules = MutableStateFlow(_state.value.apps)
    /** Per-app rules keyed by package. Missing key = no rule. */
    val appRules: StateFlow<Map<String, AppRule>> = _appRules.asStateFlow()

    private val _blockedApps = MutableStateFlow<Set<String>>(emptySet())
    private val _blockedDomains = MutableStateFlow(_state.value.domains)
    private val _lockdown = MutableStateFlow(_state.value.lockdown)
    override val blockedApps: StateFlow<Set<String>> = _blockedApps.asStateFlow()
    override val blockedDomains: StateFlow<Set<String>> = _blockedDomains.asStateFlow()
    override val lockdown: StateFlow<Boolean> = _lockdown.asStateFlow()

    private val _network = MutableStateFlow(NetworkKind.NONE)
    /** Underlying network kind that mobile/Wi-Fi rules are evaluated against. */
    val network: StateFlow<NetworkKind> = _network.asStateFlow()

    private val _screenOn = MutableStateFlow(true)
    val screenOn: StateFlow<Boolean> = _screenOn.asStateFlow()

    private val _epoch = MutableStateFlow(0L)
    /** Bumps whenever any verdict may have changed (rules, network, screen, expiry). */
    val epoch: StateFlow<Long> = _epoch.asStateFlow()

    @Volatile private var index: Index = buildIndex(_state.value)
    private var expiryJob: Job? = null

    init {
        publish(_state.value)
        watchScreen()
        watchNetwork()
        scope.launch {
            _state.drop(1).collectLatest {
                delay(400)
                withContext(Dispatchers.IO) { write(it) }
            }
        }
        if (_state.value.lockdown && _state.value.lockdownBaseline.isEmpty()) captureBaseline()
    }

    // ---- FirewallRules ----------------------------------------------------------------------

    /**
     * Effective user-rule verdict right now: always-block, active temporary block, or a matching
     * network/screen condition. Lockdown is NOT folded in (it has its own BlockReason); ask
     * [isHeldByLockdown] or use [blockReason] for everything in one call.
     */
    override fun isAppBlocked(packageName: String?): Boolean =
        packageName != null && packageName in index.blockedApps

    override fun isDomainBlocked(domain: String?): Boolean {
        if (domain.isNullOrEmpty()) return false
        val i = index
        return DomainPatterns.matches(domain, i.exact, i.suffixes)
    }

    override fun setAppBlocked(packageName: String, blocked: Boolean) = editApp(packageName) {
        // A deliberate allow/block replaces any temporary block; conditions stay for later.
        it.copy(blocked = blocked, blockedUntil = 0L, lockdownAllowed = it.lockdownAllowed || !blocked)
    }

    override fun setDomainBlocked(domain: String, blocked: Boolean) {
        val rule = DomainPatterns.normalize(domain) ?: domain.trim().lowercase()
        mutate { s -> s.copy(domains = if (blocked) s.domains + rule else s.domains - rule - domain) }
    }

    override fun setLockdown(enabled: Boolean) {
        mutate { s -> s.copy(lockdown = enabled, lockdownBaseline = if (enabled) s.lockdownBaseline else emptySet()) }
        if (enabled && _state.value.lockdownBaseline.isEmpty()) captureBaseline()
    }

    // ---- Extra API: engine ------------------------------------------------------------------

    /** Why an app's traffic is refused right now, or null if it is not. */
    fun appBlockReason(packageName: String?): BlockReason? {
        if (packageName == null) return null
        val i = index
        return when {
            packageName in i.blockedApps -> BlockReason.APP_RULE
            heldBy(i, packageName) -> BlockReason.LOCKDOWN
            else -> null
        }
    }

    /** One call for a new flow: app rules first, then domain rules. Threats are the engine's. */
    fun blockReason(packageName: String?, domain: String?): BlockReason? =
        appBlockReason(packageName) ?: if (isDomainBlocked(domain)) BlockReason.DOMAIN_RULE else null

    /**
     * True when lockdown is on and this package was installed after it was switched on and the
     * user has not allowed it. System identities ("uid:" packages) are never held.
     */
    fun isHeldByLockdown(packageName: String?): Boolean = packageName != null && heldBy(index, packageName)

    /** Packages the user explicitly let through lockdown (also implied by allowing an app). */
    fun lockdownAllowedApps(): Set<String> = index.lockdownAllowed

    private fun heldBy(i: Index, pkg: String): Boolean =
        i.lockdownOn && i.baseline.isNotEmpty() && pkg !in i.baseline && pkg !in i.lockdownAllowed &&
            !pkg.startsWith(PackageAppDirectory.SPECIAL_PREFIX)

    // ---- Extra API: per-app modes -----------------------------------------------------------

    fun rule(packageName: String): AppRule = _appRules.value[packageName] ?: AppRule.EMPTY

    /** Refuse traffic for [durationMs] from now; lapses by itself. */
    fun blockFor(packageName: String, durationMs: Long) =
        editApp(packageName) { it.copy(blocked = false, blockedUntil = System.currentTimeMillis() + durationMs) }

    fun cancelTemporaryBlock(packageName: String) = editApp(packageName) { it.copy(blockedUntil = 0L) }

    fun setBlockOnMobile(packageName: String, on: Boolean) = editApp(packageName) { it.copy(blockOnMobile = on) }
    fun setBlockOnWifi(packageName: String, on: Boolean) = editApp(packageName) { it.copy(blockOnWifi = on) }
    fun setBlockScreenOff(packageName: String, on: Boolean) = editApp(packageName) { it.copy(blockScreenOff = on) }

    /** Let a new app through lockdown without changing anything else. */
    fun allowThroughLockdown(packageName: String) = editApp(packageName) { it.copy(lockdownAllowed = true) }

    fun setNote(packageName: String, note: String) = editApp(packageName) { it.copy(note = note.take(500)) }

    /** Current standing for display. */
    fun standing(packageName: String, now: Long = System.currentTimeMillis()): AppStanding {
        val r = rule(packageName)
        return when {
            r.blocked -> AppStanding.Blocked
            r.tempActive(now) -> AppStanding.BlockedUntil(r.blockedUntil)
            isHeldByLockdown(packageName) -> AppStanding.HeldByLockdown
            r.hasConditions -> AppStanding.Conditional(packageName in index.blockedApps)
            else -> AppStanding.Allowed
        }
    }

    // ---- Extra API: bulk + undo -------------------------------------------------------------

    fun setAppsBlocked(packages: Collection<String>, blocked: Boolean) = mutate { s ->
        val apps = s.apps.toMutableMap()
        packages.forEach { p ->
            val r = (apps[p] ?: AppRule.EMPTY)
            val next = r.copy(blocked = blocked, blockedUntil = 0L, lockdownAllowed = r.lockdownAllowed || !blocked)
            if (next.isEmpty) apps.remove(p) else apps[p] = next
        }
        s.copy(apps = apps)
    }

    /** Snapshot of the given packages' rules, for Undo. */
    fun snapshot(packages: Collection<String>): Map<String, AppRule> =
        packages.associateWith { rule(it) }

    /** Put back rules captured by [snapshot]. */
    fun restore(snapshot: Map<String, AppRule>) = mutate { s ->
        val apps = s.apps.toMutableMap()
        snapshot.forEach { (p, r) -> if (r.isEmpty) apps.remove(p) else apps[p] = r }
        s.copy(apps = apps)
    }

    // ---- Extra API: domains -----------------------------------------------------------------

    /** Adds every valid domain in a pasted list (hosts, adblock or plain). */
    fun importDomains(text: String): DomainImportResult {
        val (rules, invalid) = DomainPatterns.parseList(text)
        var added = 0
        mutate { s ->
            val next = s.domains.toMutableSet()
            rules.forEach { if (next.add(it)) added++ }
            s.copy(domains = next)
        }
        return DomainImportResult(added, rules.size - added, invalid)
    }

    fun removeDomains(rules: Collection<String>) = mutate { s -> s.copy(domains = s.domains - rules.toSet()) }
    fun addDomains(rules: Collection<String>) = mutate { s -> s.copy(domains = s.domains + rules) }

    // ---- Extra API: backup ------------------------------------------------------------------

    /** Human-readable JSON of every rule (no traffic data). Safe to share. */
    fun exportRules(): String = exportJson.encodeToString(RulesFile.serializer(), _state.value.copy(lockdownBaseline = emptySet()))

    /**
     * Merges rules from [exportRules] output. App rules in the file replace local ones for the
     * same package; domains are added. Returns the number of app rules + domains read, or null if
     * the text is not a Murmur rules file.
     */
    fun importRules(text: String): Int? {
        val incoming = runCatching { json.decodeFromString(RulesFile.serializer(), text.trim()) }.getOrNull() ?: return null
        val domains = incoming.domains.mapNotNull { DomainPatterns.normalize(it) }
        mutate { s -> s.copy(apps = s.apps + incoming.apps.filterValues { !it.isEmpty }, domains = s.domains + domains) }
        return incoming.apps.size + domains.size
    }

    // ---- internals --------------------------------------------------------------------------

    private inline fun editApp(packageName: String, crossinline f: (AppRule) -> AppRule) = mutate { s ->
        val next = f(s.apps[packageName] ?: AppRule.EMPTY)
        s.copy(apps = if (next.isEmpty) s.apps - packageName else s.apps + (packageName to next))
    }

    private inline fun mutate(f: (RulesFile) -> RulesFile) {
        synchronized(lock) {
            val next = f(_state.value)
            if (next == _state.value) return
            _state.value = next
            publish(next)
        }
    }

    /** Rebuild the index from current state + environment. Call under [lock] or at init. */
    private fun publish(s: RulesFile) {
        index = buildIndex(s)
        _appRules.value = s.apps
        _blockedApps.value = index.blockedApps
        _blockedDomains.value = s.domains
        _lockdown.value = s.lockdown
        _epoch.value++
        scheduleExpiry(s)
    }

    private fun reevaluate() = synchronized(lock) { publish(_state.value) }

    private fun buildIndex(s: RulesFile): Index {
        val now = System.currentTimeMillis()
        val net = _network.value
        val screenOff = !_screenOn.value
        val blocked = HashSet<String>()
        val allowed = HashSet<String>()
        s.apps.forEach { (pkg, r) ->
            val on = r.blocked || r.tempActive(now) ||
                (r.blockOnMobile && net == NetworkKind.MOBILE) ||
                (r.blockOnWifi && net == NetworkKind.WIFI) ||
                (r.blockScreenOff && screenOff)
            if (on) blocked += pkg
            if (r.lockdownAllowed) allowed += pkg
        }
        val exact = HashSet<String>()
        val suffixes = HashSet<String>()
        s.domains.forEach { if (DomainPatterns.isWildcard(it)) suffixes += DomainPatterns.suffixOf(it) else exact += it }
        return Index(blocked, s.lockdown, s.lockdownBaseline, allowed, exact, suffixes)
    }

    private fun scheduleExpiry(s: RulesFile) {
        val now = System.currentTimeMillis()
        val next = s.apps.values.filter { it.blockedUntil > now }.minOfOrNull { it.blockedUntil }
        expiryJob?.cancel()
        expiryJob = null
        if (next == null) {
            // Drop lapsed temporary blocks so storage stays clean.
            if (s.apps.values.any { it.blockedUntil in 1..now }) scope.launch { purgeExpired() }
            return
        }
        expiryJob = scope.launch {
            delay((next - System.currentTimeMillis()).coerceAtLeast(0L) + 50L)
            purgeExpired()
        }
    }

    private fun purgeExpired() = mutate { s ->
        val now = System.currentTimeMillis()
        val apps = s.apps.mapValues { (_, r) -> if (r.blockedUntil in 1..now) r.copy(blockedUntil = 0L) else r }
            .filterValues { !it.isEmpty }
        s.copy(apps = apps)
    }

    private fun captureBaseline() {
        scope.launch(Dispatchers.IO) {
            val pkgs = runCatching {
                @Suppress("DEPRECATION")
                ctx.packageManager.getInstalledApplications(0).mapTo(HashSet()) { it.packageName }
            }.getOrDefault(hashSetOf())
            if (pkgs.isEmpty()) return@launch
            mutate { s -> if (s.lockdown) s.copy(lockdownBaseline = pkgs) else s }
        }
    }

    private fun load(): RulesFile = runCatching {
        if (!file.baseFile.exists()) RulesFile()
        else json.decodeFromString(RulesFile.serializer(), file.readFully().decodeToString())
    }.getOrElse { RulesFile() }

    private fun write(s: RulesFile) {
        val out = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            out.write(json.encodeToString(RulesFile.serializer(), s).encodeToByteArray())
            file.finishWrite(out)
        } catch (t: Throwable) {
            file.failWrite(out)
        }
    }

    private fun watchScreen() {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        _screenOn.value = pm?.isInteractive ?: true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(ctx, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val on = i.action == Intent.ACTION_SCREEN_ON
                if (_screenOn.value != on) {
                    _screenOn.value = on
                    if (_state.value.apps.values.any { it.blockScreenOff }) reevaluate()
                }
            }
        }, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun watchNetwork() {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val live = ConcurrentHashMap<Network, NetworkKind>()
        fun recompute() {
            val kind = when {
                live.values.any { it == NetworkKind.WIFI } -> NetworkKind.WIFI
                live.values.any { it == NetworkKind.MOBILE } -> NetworkKind.MOBILE
                else -> NetworkKind.NONE
            }
            if (_network.value != kind) {
                _network.value = kind
                if (_state.value.apps.values.any { it.blockOnMobile || it.blockOnWifi }) reevaluate()
            }
        }
        // NOT_VPN: we want the physical network under our own VPN, not the VPN itself.
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    live[network] = when {
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkKind.WIFI
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkKind.MOBILE
                        else -> NetworkKind.NONE
                    }
                    recompute()
                }
                override fun onLost(network: Network) { live.remove(network); recompute() }
            })
        }
    }
}
