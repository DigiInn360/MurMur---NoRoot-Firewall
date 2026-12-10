package app.murmur.core.stats

import app.murmur.MurmurApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Holder for the process-wide [TrafficStats]. Lives here (not in AppContainer, which the
 * stats area doesn't own); started as soon as the container exists so aggregation covers the
 * whole session, not only from the first visit to the Stats tab.
 */
object StatsHub {
    @Volatile private var instance: TrafficStats? = null

    fun get(): TrafficStats = instance ?: synchronized(this) {
        instance ?: MurmurApp.container.let { c ->
            TrafficStats(c.context, c.connections, c.appScope)
        }.also { instance = it }
    }

    /** Called from a constructor inside AppContainer: waits until the container is published. */
    fun startWhenReady(scope: CoroutineScope) {
        scope.launch(Dispatchers.Default) {
            repeat(400) {
                if (runCatching { get() }.isSuccess) return@launch
                delay(25)
            }
        }
    }
}
