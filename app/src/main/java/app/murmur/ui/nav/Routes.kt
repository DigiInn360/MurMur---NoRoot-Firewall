package app.murmur.ui.nav

object Routes {
    const val ONBOARDING = "onboarding"
    const val BOARD = "board"
    const val APPS = "apps"
    const val SHIELD = "shield"
    const val STATS = "stats"
    const val SETTINGS = "settings"
    const val CONNECTION = "connection/{id}"
    const val APP_DETAIL = "app/{uid}"
    fun connection(id: Long) = "connection/$id"
    fun app(uid: Int) = "app/$uid"
}
