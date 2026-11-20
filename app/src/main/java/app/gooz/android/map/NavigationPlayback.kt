package app.gooz.android.map

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import app.gooz.android.data.dataJson
import kotlinx.serialization.Serializable

@Serializable
data class NavigationPlayback(val distance: Double = 0.0, val progress: RouteProgress = RouteProgress(),
    val playing: Boolean = true, val speed: Int = 1, val follow: Boolean = true) {
    fun encode() = dataJson.encodeToString(this)

    companion object {
        fun decode(value: String) = runCatching {
            dataJson.decodeFromString<NavigationPlayback>(value).also {
                require(it.speed in setOf(1, 5, 20) && it.distance >= 0)
            }
        }.getOrDefault(NavigationPlayback())
    }
}

@Composable
internal fun rememberNavigationPlayback() = rememberSaveable(stateSaver = Saver<NavigationPlayback, String>(
    save = { it.encode() }, restore = { NavigationPlayback.decode(it) })) { mutableStateOf(NavigationPlayback()) }

@Composable
internal fun RunNavigationSimulation(path: TrackedRoute?, enabled: Boolean, state: MutableState<NavigationPlayback>, onArrived: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestArrival by rememberUpdatedState(onArrived)
    LaunchedEffect(path, enabled, state.value.playing, lifecycle) {
        if (path == null || !enabled || !state.value.playing) return@LaunchedEffect
        val source = MockNavigationPositionSource(path)
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var previousTime = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(100)
                val now = SystemClock.elapsedRealtime()
                val old = state.value
                val speed = 1.35 * old.speed
                // Never catch up suspended/background time after returning to the app.
                val distance = (old.distance + ((now - previousTime) / 1000.0).coerceIn(0.0, .5) * speed).coerceAtMost(path.length)
                val progress = source.progress(distance, now, speed)
                state.value = old.copy(distance = distance, progress = progress)
                previousTime = now
                if (progress.arrived) { latestArrival(); break }
            }
        }
    }
}
