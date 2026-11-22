package app.gooz.android.map.position

import android.content.Context
import android.hardware.*
import android.view.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.PlanPoint
import kotlin.math.round
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

enum class HeadingStatus { WAITING, READY, UNRELIABLE, UNAVAILABLE }
data class DeviceHeading(val degrees: Double? = null, val status: HeadingStatus = HeadingStatus.WAITING) {
    val label get() = when (status) {
        HeadingStatus.READY -> UiText(R.string.text_compass)
        HeadingStatus.WAITING -> UiText(R.string.text_reading_heading)
        HeadingStatus.UNRELIABLE -> UiText(R.string.text_calibrate_compass)
        HeadingStatus.UNAVAILABLE -> UiText(R.string.text_compass_unavailable)
    }
}
fun interface HeadingSource { fun readings(): Flow<DeviceHeading> }
val LocalHeadingSource = staticCompositionLocalOf<HeadingSource?> { null }

@Composable
internal fun rememberDeviceHeading(point: PlanPoint?, enabled: Boolean): DeviceHeading {
    val context = LocalContext.current; val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // A venue-local correction for magnetic north; a real positioning provider supplies its actual coordinate here.
    val lat = round((point?.y ?: 35.63) * 100) / 100
    val lon = round((point?.x ?: 139.795) * 100) / 100
    val source = LocalHeadingSource.current ?: remember(context, view, lat, lon) {
        SensorHeadingSource(context, { view.display?.rotation ?: Surface.ROTATION_0 },
            GeomagneticField(lat.toFloat(), lon.toFloat(), 0f, System.currentTimeMillis()).declination.toDouble())
    }
    var heading by remember(source) { mutableStateOf(DeviceHeading()) }
    LaunchedEffect(source, lifecycle, enabled) {
        if (enabled) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            heading = DeviceHeading()
            source.readings().collect { heading = it }
        }
    }
    return heading
}

internal class SensorHeadingSource(context: Context, private val rotation: () -> Int, private val declination: Double) : HeadingSource {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    override fun readings(): Flow<DeviceHeading> = callbackFlow {
        // Game rotation vectors deliberately have no north reference, so they are not a compass fallback.
        val vector = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        val gravity = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magnetic = manager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (vector == null && (gravity == null || magnetic == null)) { trySend(DeviceHeading(status = HeadingStatus.UNAVAILABLE)); close(); return@callbackFlow }
        val matrix = FloatArray(9); val screen = FloatArray(9)
        var acceleration: FloatArray? = null; var field: FloatArray? = null
        var previous: Double? = null; var previousTime = 0L; var previousRotation = -1
        var accuracy = SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor, value: Int) {
                if (sensor == vector || sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
                    accuracy = value
                    if (value <= SensorManager.SENSOR_STATUS_ACCURACY_LOW) { previous = null; trySend(DeviceHeading(status = HeadingStatus.UNRELIABLE)) }
                }
            }
            override fun onSensorChanged(event: SensorEvent) {
                if (vector != null) SensorManager.getRotationMatrixFromVector(matrix, event.values)
                else {
                    if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) acceleration = event.values.copyOf()
                    else if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) field = event.values.copyOf()
                    val a = acceleration ?: return; val m = field ?: return
                    if (!SensorManager.getRotationMatrix(matrix, null, a, m)) return
                }
                if (accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW) return
                if (previousTime != 0L && event.timestamp - previousTime < 40_000_000L) return
                val display = rotation()
                val axes = when (display) {
                    Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                    Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                    Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                    else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                }
                if (!SensorManager.remapCoordinateSystem(matrix, axes.first, axes.second, screen)) return
                val azimuth = headingFromScreenMatrix(screen) ?: return
                if (display != previousRotation) previous = null
                previous = smoothHeading(previous, normalizeHeading(azimuth + declination), (event.timestamp - previousTime) / 1e9)
                previousTime = event.timestamp; previousRotation = display
                trySend(DeviceHeading(previous, HeadingStatus.READY))
            }
        }
        val registered = if (vector != null) manager.registerListener(listener, vector, SensorManager.SENSOR_DELAY_GAME)
            else manager.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_GAME) && manager.registerListener(listener, magnetic, SensorManager.SENSOR_DELAY_GAME)
        if (!registered) { manager.unregisterListener(listener); trySend(DeviceHeading(status = HeadingStatus.UNAVAILABLE)); close() }
        awaitClose { manager.unregisterListener(listener) }
    }
}
