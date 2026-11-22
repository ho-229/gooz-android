package app.gooz.android

import android.content.Intent
import android.hardware.SensorManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.position.HeadingStatus
import app.gooz.android.map.position.SensorHeadingSource
import app.gooz.android.map.position.headingFromScreenMatrix
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeviceHeadingInstrumentedTest {
    @Test fun androidDisplayRotationRemapsAllFourOrientations() {
        val identity = floatArrayOf(1f,0f,0f, 0f,1f,0f, 0f,0f,1f)
        val axes = listOf(SensorManager.AXIS_X to SensorManager.AXIS_Y,
            SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X,
            SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y,
            SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X)
        axes.forEachIndexed { index, pair ->
            val screen = FloatArray(9)
            assertTrue(SensorManager.remapCoordinateSystem(identity, pair.first, pair.second, screen))
            assertEquals(index * 90.0, headingFromScreenMatrix(screen)!!, .01)
        }
    }

    /** Explicit opt-in: launches the real app but does not write or replace any account data. */
    @Test fun realSensorProviderEmitsAHeadingOrCalibrationState(): Unit = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("realSensors") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        delay(800)
        val reading = withTimeout(8_000) {
            SensorHeadingSource(context, { 0 }, 0.0).readings().first { it.status != HeadingStatus.WAITING }
        }
        assertNotEquals(HeadingStatus.UNAVAILABLE, reading.status)
        reading.degrees?.let { assertTrue(it.isFinite() && it in 0.0..<360.0) }
        android.util.Log.i("GoozCompassTest", "Real sensor status=${reading.status}, heading=${reading.degrees}")
    }
}
