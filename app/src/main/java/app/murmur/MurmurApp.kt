package app.murmur

import android.app.Application

class MurmurApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        container = AppContainer(this)
    }

    companion object {
        lateinit var instance: MurmurApp
            private set
        val container: AppContainer get() = instance.container
    }
}
