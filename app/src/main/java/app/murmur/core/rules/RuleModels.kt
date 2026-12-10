package app.murmur.core.rules

import kotlinx.serialization.Serializable

/**
 * Everything the firewall remembers about one app. The default instance means "no rule":
 * such entries are dropped from storage.
 *
 * Mode semantics (evaluated by [RulesStore.isAppBlocked], newest information wins):
 *  - [blocked]: refused on every network, always.
 *  - [blockedUntil]: refused until that wall-clock time (temporary block), then the rule lapses.
 *  - [blockOnMobile] / [blockOnWifi]: refused only while the phone's underlying network is that kind.
 *  - [blockScreenOff]: refused while the screen is off (the no-root stand-in for "in background").
 *  - [lockdownAllowed]: the user let this app through lockdown even though it is new.
 */
@Serializable
data class AppRule(
    val blocked: Boolean = false,
    val blockedUntil: Long = 0L,
    val blockOnMobile: Boolean = false,
    val blockOnWifi: Boolean = false,
    val blockScreenOff: Boolean = false,
    val lockdownAllowed: Boolean = false,
    val note: String = "",
) {
    val isEmpty: Boolean get() = this == EMPTY
    val hasConditions: Boolean get() = blockOnMobile || blockOnWifi || blockScreenOff
    fun tempActive(now: Long = System.currentTimeMillis()) = blockedUntil > now

    companion object { val EMPTY = AppRule() }
}

/** On-disk shape. Versioned so a future format can migrate. */
@Serializable
data class RulesFile(
    val version: Int = 1,
    val apps: Map<String, AppRule> = emptyMap(),
    /** Exact domains ("ads.example.com") and wildcards ("*.example.com"), normalised. */
    val domains: Set<String> = emptySet(),
    val lockdown: Boolean = false,
    /** Packages installed when lockdown was switched on. Anything outside it is "new". */
    val lockdownBaseline: Set<String> = emptySet(),
)

/** The phone's real (non-VPN) network, as far as conditional rules care. */
enum class NetworkKind { WIFI, MOBILE, NONE }

/** How an app stands right now, for UI. */
sealed interface AppStanding {
    data object Allowed : AppStanding
    data object Blocked : AppStanding
    data class BlockedUntil(val until: Long) : AppStanding
    /** Has conditions; [activeNow] says whether one applies at this moment. */
    data class Conditional(val activeNow: Boolean) : AppStanding
    data object HeldByLockdown : AppStanding
}

data class DomainImportResult(val added: Int, val alreadyBlocked: Int, val invalid: Int)
