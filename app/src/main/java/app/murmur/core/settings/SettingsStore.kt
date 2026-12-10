package app.murmur.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.murmur.core.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

private val Context.murmurSettings: DataStore<Preferences> by preferencesDataStore(name = "murmur_settings")

/**
 * Settings backed by DataStore (Preferences). Values are read ONCE, blocking, at construction so
 * every StateFlow starts with the stored value: `onboarded` never flashes the onboarding flow on
 * a returning user. After that, setters update the in-memory flow immediately and persist in the
 * background, in call order.
 */
class SettingsStore(context: Context, private val scope: CoroutineScope) : AppSettings {

    private val store = context.applicationContext.murmurSettings
    private val writeLock = Mutex()

    private object K {
        val pro = booleanPreferencesKey("pro_mode")
        val onboarded = booleanPreferencesKey("onboarded")
        val blockThreats = booleanPreferencesKey("block_threats")
        val boot = booleanPreferencesKey("auto_start_on_boot")
        val dns = stringPreferencesKey("dns_server")
        val theme = stringPreferencesKey("theme")
        val disclosure = booleanPreferencesKey("vpn_disclosure_accepted")
    }

    private val initial: Preferences = runBlocking {
        runCatching { store.data.first() }.getOrDefault(emptyPreferences())
    }

    private val _pro = MutableStateFlow(initial[K.pro] ?: false)
    private val _onboarded = MutableStateFlow(initial[K.onboarded] ?: false)
    private val _blockThreats = MutableStateFlow(initial[K.blockThreats] ?: true)
    private val _boot = MutableStateFlow(initial[K.boot] ?: false)
    private val _dns = MutableStateFlow(initial[K.dns]?.takeIf { DnsPresets.isValidIp(it) } ?: DnsPresets.DEFAULT)
    private val _theme = MutableStateFlow(initial[K.theme]?.takeIf { it in THEMES } ?: "dark")
    private val _disclosure = MutableStateFlow(initial[K.disclosure] ?: false)

    override val proMode: StateFlow<Boolean> = _pro
    override val onboarded: StateFlow<Boolean> = _onboarded
    override val blockThreats: StateFlow<Boolean> = _blockThreats
    override val autoStartOnBoot: StateFlow<Boolean> = _boot
    override val dnsServer: StateFlow<String> = _dns
    override val theme: StateFlow<String> = _theme

    /**
     * True once the user affirmed the VPN prominent disclosure (Google Play VpnService policy).
     * Anything that triggers the system VPN consent dialog must check this first and show
     * [app.murmur.ui.onboarding.VpnDisclosureDialog] when it is false.
     */
    val vpnDisclosureAccepted: StateFlow<Boolean> = _disclosure

    override fun setProMode(v: Boolean) = put(_pro, K.pro, v)
    override fun setOnboarded(v: Boolean) = put(_onboarded, K.onboarded, v)
    override fun setBlockThreats(v: Boolean) = put(_blockThreats, K.blockThreats, v)
    override fun setAutoStartOnBoot(v: Boolean) = put(_boot, K.boot, v)
    override fun setDnsServer(v: String) {
        val ip = v.trim()
        if (DnsPresets.isValidIp(ip)) put(_dns, K.dns, ip) // invalid input is ignored, never stored

    }
    override fun setTheme(v: String) = put(_theme, K.theme, if (v in THEMES) v else "dark")
    fun setVpnDisclosureAccepted(v: Boolean) = put(_disclosure, K.disclosure, v)

    private fun <T> put(flow: MutableStateFlow<T>, key: Preferences.Key<T>, value: T) {
        if (flow.value == value) return
        flow.value = value
        scope.launch { writeLock.withLock { runCatching { store.edit { it[key] = value } } } }
    }

    /** User-facing preferences as JSON (no capture data, no identifiers). */
    fun exportJson(): String = JSONObject().apply {
        put("format", "murmur-settings")
        put("version", 1)
        put("proMode", _pro.value)
        put("blockThreats", _blockThreats.value)
        put("autoStartOnBoot", _boot.value)
        put("dnsServer", _dns.value)
        put("theme", _theme.value)
    }.toString(2)

    /** Applies a file produced by [exportJson]. Returns false when the file isn't one. Unknown or invalid fields are skipped. */
    fun importJson(json: String): Boolean {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return false
        if (o.optString("format") != "murmur-settings") return false
        if (o.has("proMode")) setProMode(o.optBoolean("proMode"))
        if (o.has("blockThreats")) setBlockThreats(o.optBoolean("blockThreats"))
        if (o.has("autoStartOnBoot")) setAutoStartOnBoot(o.optBoolean("autoStartOnBoot"))
        o.optString("dnsServer").takeIf { DnsPresets.isValidIp(it) }?.let(::setDnsServer)
        o.optString("theme").takeIf { it in THEMES }?.let(::setTheme)
        return true
    }

    companion object {
        /** Night board is the default; light only when the user explicitly picks it. No "system" option. */
        val THEMES = setOf("light", "dark")
    }
}
