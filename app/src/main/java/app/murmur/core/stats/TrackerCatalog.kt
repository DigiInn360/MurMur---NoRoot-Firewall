package app.murmur.core.stats

/**
 * Attributes well-known advertising, analytics and attribution endpoints to the company that
 * runs them. Only domains that exist for tracking or ads are listed (never a company's main
 * product domains), so blocking a whole company here doesn't break its apps' core features.
 * Attribution is information, not a threat verdict: it never paints a row amber.
 */
object TrackerCatalog {
    private val byDomain: Map<String, String> = buildMap {
        fun co(company: String, vararg domains: String) = domains.forEach { put(it, company) }
        co("Google",
            "doubleclick.net", "googleadservices.com", "googlesyndication.com", "google-analytics.com",
            "googletagmanager.com", "googletagservices.com", "app-measurement.com", "adservice.google.com",
            "firebase-settings.crashlytics.com", "crashlytics.com", "admob.com", "2mdn.net")
        co("Meta", "an.facebook.com", "connect.facebook.net")
        co("Amazon", "amazon-adsystem.com", "aax.amazon-adsystem.com", "assoc-amazon.com")
        co("Microsoft", "clarity.ms", "bat.bing.com", "ads.msn.com", "adnxs.com", "appcenter.ms")
        co("ByteDance / TikTok", "analytics.tiktok.com", "ads.tiktok.com", "pangle.io", "pangolin-sdk-toutiao.com", "byteoversea.com")
        co("AppsFlyer", "appsflyer.com", "appsflyersdk.com")
        co("Adjust", "adjust.com", "adjust.io")
        co("Branch", "branch.io", "app.link")
        co("Unity Ads", "unityads.unity3d.com", "unity3d.services", "config.uca.cloud.unity3d.com")
        co("AppLovin", "applovin.com", "applvn.com")
        co("ironSource", "supersonicads.com", "ironsrc.com", "ironsrc.mobi")
        co("Vungle / Liftoff", "vungle.com", "liftoff.io")
        co("InMobi", "inmobi.com")
        co("Chartboost", "chartboost.com")
        co("Mintegral", "rayjump.com", "mintegral.com")
        co("Yahoo", "flurry.com", "ads.yahoo.com", "analytics.yahoo.com")
        co("Yandex", "appmetrica.yandex.net", "mc.yandex.ru", "adfox.yandex.ru")
        co("Mixpanel", "mixpanel.com")
        co("Amplitude", "amplitude.com")
        co("Segment", "segment.io", "segment.com")
        co("Braze", "braze.com", "appboy.com")
        co("OneSignal", "onesignal.com")
        co("Criteo", "criteo.com", "criteo.net")
        co("Taboola", "taboola.com")
        co("Outbrain", "outbrain.com")
        co("comScore", "scorecardresearch.com")
        co("Adobe", "omtrdc.net", "demdex.net", "2o7.net")
        co("X (Twitter)", "ads-twitter.com", "ads-api.twitter.com", "analytics.twitter.com")
        co("Snap", "sc-analytics.appspot.com", "tr.snapchat.com")
        co("Sentry", "sentry.io")
        co("New Relic", "nr-data.net")
        co("Bugsnag", "bugsnag.com")
    }

    /** All catalogued domains for [company], e.g. to block the company in one tap. */
    fun domainsOf(company: String): List<String> = byDomain.filterValues { it == company }.keys.sorted()

    /** Suffix walk: "ssl.google-analytics.com" -> Google. */
    fun companyFor(domain: String?): String? {
        if (domain.isNullOrEmpty()) return null
        val d = domain.trimEnd('.').lowercase()
        var i = 0
        while (true) {
            byDomain[d.substring(i)]?.let { return it }
            val dot = d.indexOf('.', i)
            if (dot < 0 || d.indexOf('.', dot + 1) < 0) return null
            i = dot + 1
        }
    }
}
