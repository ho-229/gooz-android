package app.gooz.android

import android.Manifest
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.*
import app.gooz.android.map.position.*
import app.gooz.android.map.routing.Maneuver
import app.gooz.android.map.routing.RouteCue
import app.gooz.android.map.routing.RouteProgress
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ArCameraTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun immersiveInstructionsLeaveTheCentreOfTheCameraClear() {
        val context = compose.activity
        val cue = RouteCue(Maneuver.RIGHT, app.gooz.android.i18n.UiText(R.string.text_turn_right), 35.0)
        var hint by mutableStateOf<Int?>(null)
        var closed = false
        compose.setContent {
            androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                ArGuidanceControls(cue, hint) { closed = true }
            }
        }
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val turn = compose.onNodeWithText(context.getString(R.string.text_turn_right))
        turn.assertIsDisplayed()
        assertTrue(turn.fetchSemanticsNode().boundsInRoot.bottom < screen.center.y)
        compose.runOnIdle { hint = R.string.pos_ar_heading }
        turn.assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.pos_ar_heading)).assertIsDisplayed()
        val back = compose.onNodeWithText(context.getString(R.string.ar_return_map))
        assertTrue(back.fetchSemanticsNode().boundsInRoot.top > screen.center.y)
        back.performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun arCameraRendersOrFallsBackWhenTheEmulatorLacksCameraZero() {
        val context = compose.activity
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
        val position = PositionState("1F")
        val viewport = ArViewport()
        val recognizedFrames = java.util.concurrent.atomic.AtomicInteger()
        val point = PlanPoint(139.797,35.63)
        var showing by mutableStateOf(true)
        compose.setContent {
            LaunchedEffect(Unit) { position.anchor(point,"1F") }
            LandmarkPosition(position,true,DeviceHeading(0.0,HeadingStatus.READY),viewport)
            if (showing) ArNavigationView(viewport,null,RouteProgress(),null,
                matchSigns = { recognizedFrames.incrementAndGet(); emptyList() }) { showing = false }
        }
        // Some emulator images expose rear camera 10 while ARCore requests camera 0.
        val unavailableEmulator = Build.FINGERPRINT.contains("sdk_gphone") &&
            "0" !in context.getSystemService(CameraManager::class.java).cameraIdList
        if (unavailableEmulator) {
            compose.waitUntil(20_000) { position.generation > 1 && position.mode != PositionMode.LANDMARKS }
            compose.runOnIdle { assertEquals(point, position.observation?.point) }
            return
        }
        compose.waitUntil(20_000) {
            var rendered = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val frame = viewport.preview?.takeIf { it.isAvailable }?.getBitmap(16,16)
                if (frame != null) {
                    val colors = IntArray(256)
                    frame.getPixels(colors,0,16,0,0,16,16)
                    rendered = colors.distinct().size > 5
                    frame.recycle()
                }
            }
            rendered
        }
        compose.waitUntil(20_000) { recognizedFrames.get() > 0 }
        compose.onNodeWithText(context.getString(R.string.ar_return_map)).performClick()
        compose.runOnIdle { assertFalse(showing); assertNull(viewport.preview) }
    }
}
