package app.gooz.android.map.position

import android.annotation.SuppressLint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.gooz.android.R
import app.gooz.android.map.PlanPoint
import app.gooz.android.map.routing.GuideNode
import app.gooz.android.map.routing.NavigationFix
import kotlinx.coroutines.delay

internal enum class PositionMode { OFF, DEVICE, LANDMARKS }

@Stable
internal class PositionState(level: String) {
    var mode by mutableStateOf(PositionMode.OFF)
        private set
    var generation by mutableIntStateOf(0)
        private set
    var floor by mutableStateOf(level)
    var fix by mutableStateOf<NavigationFix?>(null)
    var message by mutableStateOf<Int?>(R.string.pos_wait)
    val needsCalibration get() = when (mode) {
        PositionMode.DEVICE -> fix == null && observation == null && message == R.string.pos_low
        PositionMode.LANDMARKS -> fix == null && observation == null
        PositionMode.OFF -> false
    }
    var measurement by mutableStateOf<NavigationFix?>(null)
    var observation by mutableStateOf<NavigationFix?>(null)
    var sign by mutableStateOf<PlanPoint?>(null)
    fun useSign(node: GuideNode) {
        anchor(node.point, node.level)
    }
    fun anchor(point: PlanPoint, level: String) {
        if (mode != PositionMode.LANDMARKS) select(PositionMode.LANDMARKS)
        fix = null
        floor = level
        sign = point
        observation = NavigationFix(point, floor, 0.0, SystemClock.elapsedRealtime())
        message = null
    }
    fun reset() {
        sign = null
        observation = null
        measurement = null
        fix = null
        message = R.string.pos_wait
    }
    fun select(value: PositionMode) {
        reset()
        generation++
        mode = value
    }
}

@SuppressLint("MissingPermission")
@Composable
internal fun DevicePosition(state: PositionState, active: Boolean) {
    val context = LocalContext.current
    val manager = context.getSystemService(LocationManager::class.java)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state.mode, state.generation, active, lifecycle, state.floor) {
        if (!active) return@LaunchedEffect
        if (state.mode == PositionMode.OFF) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED) state.select(PositionMode.DEVICE)
            }
            return@LaunchedEffect
        }
        if (state.mode != PositionMode.DEVICE) return@LaunchedEffect
        val generation = state.generation
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val started = SystemClock.elapsedRealtime()
            var latest = -1L
            val precise = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            val lifetime = if (precise) 6000L else 10 * 60_000L
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (state.generation != generation) return
                    val time = location.elapsedRealtimeNanos / 1_000_000
                    if (SystemClock.elapsedRealtime() - time !in 0..lifetime || time < latest || !location.hasAccuracy() ||
                        !location.accuracy.isFinite() || location.accuracy < 0f) return
                    latest = time
                    val reading = NavigationFix(PlanPoint(location.longitude, location.latitude), state.floor,
                        location.bearing.toDouble(), time, location.accuracy.toDouble(), location.speed.toDouble())
                    state.measurement = reading
                    if (!precise || location.accuracy > 25f) return
                    state.fix = reading
                    state.message = null
                }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
                @Deprecated("Legacy provider callback")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            }
            try {
                if (!precise && context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    state.message = R.string.pos_permission
                    return@repeatOnLifecycle
                }
                val providers = manager.allProviders.filter { provider ->
                    provider == LocationManager.NETWORK_PROVIDER ||
                        provider == LocationManager.GPS_PROVIDER ||
                        (android.os.Build.VERSION.SDK_INT >= 31 && provider == LocationManager.FUSED_PROVIDER)
                }.filter { provider ->
                    try {
                        manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
                        manager.getLastKnownLocation(provider)?.let(listener::onLocationChanged)
                        true
                    } catch (_: SecurityException) {
                        // Older Android versions may require fine permission for individual providers.
                        false
                    }
                }
                while (true) {
                    val now = SystemClock.elapsedRealtime()
                    if (state.fix?.let { now - it.timeMillis > 6000 } == true) state.fix = null
                    if (now - latest > lifetime) state.measurement = null
                    state.message = when {
                        !precise -> R.string.pos_low
                        providers.none(manager::isProviderEnabled) -> R.string.pos_disabled
                        state.fix != null -> null
                        state.measurement != null || now - started > 12000 -> R.string.pos_low
                        else -> R.string.pos_wait
                    }
                    delay(1000)
                }
            } catch (_: SecurityException) { state.message = R.string.pos_permission }
            finally {
                manager.removeUpdates(listener)
                if (state.generation == generation) { state.fix = null; state.measurement = null }
            }
        }
    }
}
