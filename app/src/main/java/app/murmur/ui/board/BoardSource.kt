package app.murmur.ui.board

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.murmur.BuildConfig
import app.murmur.MurmurApp
import app.murmur.core.model.Connection
import app.murmur.core.model.ConnectionStore
import app.murmur.core.model.FirewallRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Where the board reads from. Real capture by default; in debug builds only, the user can
 * switch to [DemoFeed] from the overflow menu. Release builds can never reach the demo:
 * every path is gated on the compile-time constant BuildConfig.DEBUG.
 */
internal object BoardSource {
    private val _demo = MutableStateFlow(false)
    val demo: StateFlow<Boolean> = _demo

    fun setDemo(on: Boolean) {
        if (!BuildConfig.DEBUG) return
        _demo.value = on
        if (on) DemoFeed.start() else DemoFeed.stop()
    }

    fun store(): ConnectionStore =
        if (BuildConfig.DEBUG && _demo.value) DemoFeed else MurmurApp.container.connections

    /** Demo connections carry negative ids so they can never touch the real store or real rules. */
    fun isDemo(id: Long) = BuildConfig.DEBUG && id < 0

    fun storeFor(id: Long): ConnectionStore = if (isDemo(id)) DemoFeed else MurmurApp.container.connections

    fun rulesFor(c: Connection): FirewallRules = if (isDemo(c.id)) DemoFeed.rules else MurmurApp.container.rules
    fun rulesFor(id: Long): FirewallRules = if (isDemo(id)) DemoFeed.rules else MurmurApp.container.rules
}

@Composable
internal fun rememberBoardStore(): Pair<ConnectionStore, Boolean> {
    val demo by BoardSource.demo.collectAsState()
    val on = BuildConfig.DEBUG && demo
    return (if (on) DemoFeed else MurmurApp.container.connections) to on
}

/**
 * Pinned destinations: a short watch list the user keeps at the top of the board.
 * UI-only preference, stored on-device in this area's own SharedPreferences file.
 */
internal object PinStore {
    private const val FILE = "board_prefs"
    private const val KEY = "pinned_destinations"
    private val _pins = MutableStateFlow<Set<String>>(emptySet())
    private var loaded = false
    val pins: StateFlow<Set<String>> get() { ensure(); return _pins }

    private fun prefs() = MurmurApp.instance.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private fun ensure() {
        if (loaded) return
        loaded = true
        _pins.value = prefs().getStringSet(KEY, emptySet())?.toSet().orEmpty()
    }

    fun toggle(destination: String) {
        ensure()
        val next = if (destination in _pins.value) _pins.value - destination else _pins.value + destination
        _pins.value = next
        prefs().edit().putStringSet(KEY, next).apply()
    }
}

/** Heuristic parent domain for the "*.parent" wildcard option: last two labels, or three for co.uk-style suffixes. */
internal fun parentDomain(domain: String): String? {
    val labels = domain.trimEnd('.').split('.').filter { it.isNotEmpty() }
    if (labels.size <= 2) return null
    if (labels.all { it.toIntOrNull() != null }) return null // an IP, not a name
    val tld = labels.last()
    val sld = labels[labels.size - 2]
    val take = if (tld.length == 2 && sld.length <= 3 && sld in setOf("co", "com", "net", "org", "gov", "ac", "edu", "ne", "or")) 3 else 2
    if (labels.size <= take) return null
    return labels.takeLast(take).joinToString(".")
}
