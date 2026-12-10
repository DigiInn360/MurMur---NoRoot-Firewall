package app.murmur.core.apps

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.core.content.ContextCompat
import app.murmur.core.model.AppDirectory
import app.murmur.core.model.AppInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PackageManager-backed [AppDirectory].
 *
 * Packet-path contract: [forUid] and [forPackage] read an immutable snapshot through a volatile
 * reference: no locks, no IPC, no IO. The snapshot is built once in the background at
 * construction (the first caller that arrives before it is ready waits for that one build) and
 * rebuilt whenever a package is added, removed or replaced.
 *
 * Uid handling:
 *  - Well-known system uids (root, system, media, DNS, ...) get friendly names and a synthetic
 *    package name `uid:<n>` so rules can still target them (see [specialPackage]).
 *  - Multi-user / work-profile uids (userId * 100000 + appId) resolve through their appId.
 *  - Shared uids (several packages on one uid) resolve to one canonical package: the one with a
 *    launcher entry, otherwise the first alphabetically. Rules are keyed by that package.
 */
class PackageAppDirectory(context: Context) : AppDirectory {

    private val ctx = context.applicationContext
    private val pm: PackageManager = ctx.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class Snapshot(
        val byAppId: Map<Int, AppInfo>,
        val byPackage: Map<String, AppInfo>,
        val internet: List<AppInfo>,
    )

    @Volatile private var snapshot: Snapshot? = null
    private val loadLock = Object()

    /** Bitmaps are the expensive part; keep the recently shown ones. */
    private val icons = LruCache<String, Drawable>(160)

    private val _version = MutableStateFlow(0)
    /** Increments every time the installed-app set changes. UIs re-query [installed] on change. */
    val version: StateFlow<Int> = _version.asStateFlow()

    private val _newInternetApps = MutableSharedFlow<AppInfo>(extraBufferCapacity = 16)
    /**
     * HOOK: emits when a freshly installed (not updated) app requests INTERNET. The engine or a
     * notification owner can collect this to post "New app wants internet: Allow / Block", and the
     * firewall's lockdown will already be holding it (see RulesStore.isHeldByLockdown).
     */
    val newInternetApps: SharedFlow<AppInfo> = _newInternetApps.asSharedFlow()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val pkg = intent.data?.schemeSpecificPart ?: return
            val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
            icons.remove(pkg)
            scope.launch {
                rebuild()
                _version.value++
                if (intent.action == Intent.ACTION_PACKAGE_ADDED && !replacing) {
                    snapshot?.internet?.firstOrNull { it.packageName == pkg }?.let { _newInternetApps.tryEmit(it) }
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        // Package broadcasts are protected system broadcasts; they still reach a non-exported receiver.
        ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch { ensureLoaded() }
    }

    // ---- AppDirectory ----------------------------------------------------------------------

    override fun forUid(uid: Int): AppInfo? {
        special(uid)?.let { return it }
        val appId = uid % PER_USER_RANGE
        special(appId)?.let { return it.copy(uid = uid) }
        if (appId in ISOLATED_FIRST..ISOLATED_LAST) {
            return AppInfo(uid, specialPackage(uid), "Isolated process", isSystem = true)
        }
        val hit = ensureLoaded().byAppId[appId] ?: return null
        return if (hit.uid == uid) hit else hit.copy(uid = uid)
    }

    override fun forPackage(packageName: String): AppInfo? {
        if (packageName.startsWith(SPECIAL_PREFIX)) {
            return packageName.removePrefix(SPECIAL_PREFIX).toIntOrNull()?.let { forUid(it) }
        }
        return ensureLoaded().byPackage[packageName]
    }

    /** Cached; the first call per package loads from PackageManager, so call off the main thread. */
    override fun icon(packageName: String): Drawable? {
        if (packageName.startsWith(SPECIAL_PREFIX)) return null
        icons.get(packageName)?.let { return it }
        val d = runCatching { pm.getApplicationIcon(packageName) }.getOrNull() ?: return null
        icons.put(packageName, d)
        return d
    }

    /** Apps that request INTERNET, plus the well-known system uids, sorted by label. */
    override suspend fun installed(): List<AppInfo> = withContext(Dispatchers.IO) {
        ensureLoaded().internet + SPECIAL.keys.sorted().map { special(it)!! }
    }

    // ---- extra API -------------------------------------------------------------------------

    /** True when [uid] is one of the well-known system identities rather than an installed app. */
    fun isSpecialUid(uid: Int): Boolean = special(uid % PER_USER_RANGE) != null

    /** Force a rebuild (e.g. after the user returns from system settings). */
    fun refresh() { scope.launch { rebuild(); _version.value++ } }

    // ---- loading ---------------------------------------------------------------------------

    private fun ensureLoaded(): Snapshot {
        snapshot?.let { return it }
        synchronized(loadLock) {
            snapshot?.let { return it }
            return build().also { snapshot = it }
        }
    }

    private fun rebuild() {
        val fresh = build()
        synchronized(loadLock) { snapshot = fresh }
    }

    @Suppress("DEPRECATION")
    private fun build(): Snapshot {
        val packages: List<PackageInfo> = runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            } else {
                pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
            }
        }.getOrDefault(emptyList())

        val launchable: Set<String> = runCatching {
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = if (Build.VERSION.SDK_INT >= 33) {
                pm.queryIntentActivities(i, PackageManager.ResolveInfoFlags.of(0))
            } else pm.queryIntentActivities(i, 0)
            list.mapTo(HashSet()) { it.activityInfo.packageName }
        }.getOrDefault(emptySet())

        val byPackage = HashMap<String, AppInfo>(packages.size * 2)
        val candidatesByAppId = HashMap<Int, MutableList<AppInfo>>()
        val internet = ArrayList<AppInfo>()

        for (p in packages) {
            val ai: ApplicationInfo = p.applicationInfo ?: continue
            val label = runCatching { ai.loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: p.packageName
            // "System" means a background system component. Pre-installed apps the user opens
            // (browser, mail, store) are launchable and stay visible by default.
            val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 && p.packageName !in launchable
            val info = AppInfo(ai.uid, p.packageName, label, system)
            byPackage[p.packageName] = info
            candidatesByAppId.getOrPut(ai.uid % PER_USER_RANGE) { mutableListOf() }.add(info)
            if (p.requestedPermissions?.contains(Manifest.permission.INTERNET) == true) internet += info
        }

        val byAppId = HashMap<Int, AppInfo>(candidatesByAppId.size * 2)
        for ((appId, list) in candidatesByAppId) {
            byAppId[appId] = if (list.size == 1) list[0]
            else list.firstOrNull { it.packageName in launchable } ?: list.minBy { it.packageName }
        }
        // Shared uids: show one row per uid, keyed by the canonical package.
        val canonical = byAppId.values.mapTo(HashSet()) { it.packageName }
        val internetRows = internet
            .filter { it.packageName in canonical && (it.uid % PER_USER_RANGE) !in SPECIAL }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })

        return Snapshot(byAppId, byPackage, internetRows)
    }

    companion object {
        const val SPECIAL_PREFIX = "uid:"
        private const val PER_USER_RANGE = 100_000
        private const val ISOLATED_FIRST = 99_000
        private const val ISOLATED_LAST = 99_999

        /** Friendly names for uids that are not ordinary apps. Plain language first. */
        private val SPECIAL: Map<Int, String> = mapOf(
            0 to "Root (kernel)",
            1000 to "Android system",
            1001 to "Phone and SIM",
            1013 to "Media server",
            1021 to "GPS",
            1051 to "DNS resolver",
            1052 to "Tethering DNS",
            1073 to "Network stack",
            2000 to "ADB shell",
            9999 to "Unknown (nobody)",
        )

        fun specialPackage(uid: Int) = "$SPECIAL_PREFIX$uid"

        private fun special(uid: Int): AppInfo? =
            SPECIAL[uid]?.let { AppInfo(uid, specialPackage(uid), it, isSystem = true) }

        /** Synthetic row for a uid nothing could resolve (e.g. -1 from the engine). */
        fun unknown(uid: Int) = AppInfo(uid, specialPackage(uid), if (uid < 0) "Unknown app" else "Unknown app (uid $uid)", isSystem = true)
    }
}
