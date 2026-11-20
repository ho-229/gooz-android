package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.flow.MutableStateFlow
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.style.sources.GeoJsonSource
import android.graphics.RectF
import app.gooz.android.map.*
import org.junit.Assert.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.VenueMapScreen
import app.gooz.android.ui.theme.GoozTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.hamcrest.Matcher
import org.maplibre.android.maps.MapView
import java.io.File

/** Exercises the actual map and simulated position source; never touches account storage. */
@RunWith(AndroidJUnit4::class)
class VenueNavigationIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val headings = MutableStateFlow(DeviceHeading(0.0, HeadingStatus.READY))
    private fun open(address: String? = "東A-01"): StateRestorationTester {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        return StateRestorationTester(compose).also { restore ->
            restore.setContent { CompositionLocalProvider(LocalHeadingSource provides HeadingSource { headings }) { GoozTheme { VenueMapScreen(emptyList(), address, 1, {}, {}) } } }
            compose.waitUntil(20_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        }
    }
    private fun nativeMap(): MapLibreMap {
        var result: MapLibreMap? = null
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Read rendered navigation layers"
            override fun perform(controller: UiController, view: View) { (view as MapView).getMapAsync { result = it } }
        })
        return checkNotNull(result)
    }
    private fun <T> main(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST") return result as T
    }
    private fun chooseOrigin(query: String, id: String) {
        compose.onNodeWithTag("guide-origin").performScrollTo().performClick()
        compose.onNodeWithTag("guide-origin-search").performTextInput(query)
        compose.onNodeWithTag("guide-origin-$id").performScrollTo().performClick()
    }
    private fun start() {
        try { compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("guide-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() } }
        catch (error: Exception) { screenshot("start-failure"); compose.onRoot().printToLog("NavigationFailure"); throw error }
        compose.onNodeWithTag("guide-start").performClick()
        compose.onNodeWithTag("guide-arrive").assertDoesNotExist()
        compose.onNodeWithTag("navigation-maneuver").assertExists()
    }
    private fun remaining() = compose.onNodeWithTag("navigation-remaining").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text
    private fun dragMap() {
        val map = nativeMap()
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Browse the map while navigation stays active"
            override fun perform(controller: UiController, view: View) {
                val location = IntArray(2).also(view::getLocationOnScreen)
                val downTime = SystemClock.uptimeMillis()
                for (step in 0..21) {
                    val action = when (step) { 0 -> MotionEvent.ACTION_DOWN; 21 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
                    val padding = map.cameraPosition.padding ?: DoubleArray(4)
                    val x = padding[0].toFloat() + (view.width - padding[0].toFloat()) * (.18f + .3f * minOf(step, 20) / 20f)
                    val y = (view.height - padding[3].toFloat()) * .65f
                    val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                        location[0] + x, location[1] + y,
                        if (step == 21) 0f else 1f, 1f, 0, 1f, 1f, 0, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { check(controller.injectMotionEvent(event)) } finally { event.recycle() }
                    controller.loopMainThreadForAtLeast(16)
                }
            }
        })
    }
    private fun screenshot(name: String) {
        val image = instrumentation.uiAutomation.takeScreenshot()
        val directory = File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "navigation").apply { mkdirs() }
        File(directory, "$name-${instrumentation.targetContext.resources.configuration.orientation}.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
    @Test fun continuousPositionAutoArrivesAndPauseRestoreKeepsProgress() {
        val restore = open()
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        chooseOrigin("东7", "east7@1F")
        start()
        compose.onNodeWithTag("simulation-pause").performClick()
        compose.onNodeWithText("继续模拟").assertExists()
        val paused = remaining()
        val map = nativeMap()
        headings.value = DeviceHeading(90.0, HeadingStatus.READY)
        compose.waitUntil(5_000) { main {
            map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "navigation-position").any { it.getNumberProperty("bearing").toInt() == 90 }
        } }
        assertEquals(paused, remaining())
        headings.value = DeviceHeading(status = HeadingStatus.UNAVAILABLE)
        compose.waitUntil(5_000) { main {
            map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "navigation-position").isEmpty() &&
                map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "navigation-position-unknown").isNotEmpty()
        } }
        headings.value = DeviceHeading(45.0, HeadingStatus.READY)
        compose.onNodeWithTag("navigation-overview").assertDoesNotExist()
        compose.onNodeWithContentDescription("回到当前位置").assertExists()
        compose.onNodeWithTag("navigation-recenter").performClick()
        compose.onNodeWithTag("navigation-recenter").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "跟随中"))
        dragMap()
        compose.waitUntil(5_000) { compose.onAllNodes(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "未跟随")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(paused, remaining())
        compose.onNodeWithTag("navigation-recenter").performClick()
        compose.onNodeWithTag("navigation-recenter").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "跟随中"))
        screenshot("continuous-navigation")
        restore.emulateSavedInstanceStateRestore()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("navigation-remaining").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(paused, remaining())
        compose.onNodeWithText("继续模拟").assertExists()
        compose.onNodeWithTag("simulation-speed-20").performClick()
        compose.onNodeWithTag("simulation-pause").performClick()
        compose.waitUntil(25_000) { compose.onAllNodesWithText("已自动结束导航").fetchSemanticsNodes().isNotEmpty() }
        screenshot("automatic-arrival")
        compose.onNodeWithTag("navigation-end").performClick()
        compose.onNodeWithTag("selected-table").assertTextEquals("東A-01")
    }

    @Test fun floorTransitionIsAutomaticFromSimulatedFloorAndEndingCanBeCancelled() {
        open(null)
        compose.onNodeWithTag("drawer-search").performClick()
        if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performTextInput("南馆")
        compose.onNodeWithTag("map-search-list").performScrollToNode(hasTestTag("map-place-south"))
        compose.onNodeWithTag("map-place-south").performClick()
        var map = nativeMap()
        val south = fixtureVenue("c108").placesById.getValue("south").point
        compose.waitForIdle()
        main { map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(south.y, south.x), 18.0)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("indoor-floor-4F").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(main { map.getStyle()!!.getSourceAs<GeoJsonSource>("indoor-transfers")!!.querySourceFeatures(null).isEmpty() })
        screenshot("no-route-no-transfers")
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        compose.onNodeWithTag("guide-target-south@4F").performScrollTo().performClick()
        chooseOrigin("南馆", "south@1F")
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("guide-preview") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("guide-preview").performClick()
        start()
        map = nativeMap()
        compose.onNodeWithTag("simulation-pause").performClick()
        compose.onNodeWithTag("navigation-maneuver").assertTextEquals("1F → 4F")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("indoor-floor-4F").fetchSemanticsNodes().isNotEmpty() }
        val distance = remaining()
        compose.waitUntil(10_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "indoor-transfer-icons", "indoor-transfer-next").isNotEmpty() } }
        screenshot("floor-navigation")
        compose.onNodeWithTag("indoor-floor-4F").performClick()
        compose.onNodeWithTag("navigation-maneuver").assertTextEquals("1F → 4F")
        compose.onNodeWithContentDescription("回到当前位置").assertExists()
        assertEquals(distance, remaining())
        compose.waitUntil(5_000) { main {
            map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "navigation-position").isEmpty() &&
                map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "indoor-transfer-icons", "indoor-transfer-next").any { it.getStringProperty("id") == "south@4F" }
        } }
        screenshot("browsing-floor-4F")
        compose.onNodeWithTag("navigation-recenter").performClick()
        compose.onNodeWithContentDescription("南馆 1F 南 1、2 馆 · 同人区，已选中").assertExists()
        compose.onNodeWithTag("navigation-end").performClick()
        compose.onNodeWithText("继续指引").performClick()
        compose.onNodeWithText("继续模拟").assertExists()
        compose.onNodeWithTag("simulation-speed-20").performClick()
        compose.onNodeWithTag("simulation-pause").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("已自动结束导航").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("simulation-restart").performClick()
        compose.onNodeWithTag("simulation-pause").assertExists()
        compose.onNodeWithTag("navigation-end").performClick()
        compose.onNodeWithTag("guide-confirm-end").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        map = nativeMap()
        compose.waitUntil(5_000) { main { map.getStyle()!!.getSourceAs<GeoJsonSource>("indoor-transfers")!!.querySourceFeatures(null).isEmpty() } }
    }

    @Test fun stationaryIndoorTransferShowsExitRouteWithoutChangingSelectedFloor() {
        open("東イ-14")
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        chooseOrigin("西", "west@4F")
        start()
        compose.onNodeWithTag("simulation-pause").performScrollTo().performClick()
        val map = nativeMap()
        val paused = remaining()
        compose.onNodeWithTag("navigation-maneuver").assertTextEquals("4F → 2F")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("indoor-floor-4F").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("indoor-floor-4F").assertContentDescriptionContains("已选中", substring = true)
        compose.waitUntil(5_000) { main {
            map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "guide-lines").any { !it.getBooleanProperty("sameFloor") }
        } }
        screenshot("stationary-indoor-transfer")
        compose.onNodeWithTag("indoor-floor-1F").performClick()
        compose.waitUntil(5_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "navigation-position").isEmpty() } }
        compose.onNodeWithTag("navigation-recenter").performClick()
        compose.waitUntil(5_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "guide-lines").isNotEmpty() } }
        assertEquals(paused, remaining())
    }

    @Test fun w48IndoorRouteRendersWithoutGridStairStepsAndStillArrives() {
        open("東W-48")
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        chooseOrigin("东7", "east7@1F")
        start()
        compose.onNodeWithTag("simulation-pause").performClick()
        val map = nativeMap()
        compose.waitUntil(5_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "guide-lines").isNotEmpty() } }
        assertTrue(main { map.getStyle()!!.getSourceAs<GeoJsonSource>("indoor-transfers")!!.querySourceFeatures(null).isEmpty() })
        screenshot("w48-straightened-route")
        compose.onNodeWithTag("simulation-speed-20").performClick()
        compose.onNodeWithTag("simulation-pause").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("已自动结束导航").fetchSemanticsNodes().isNotEmpty() }
        screenshot("w48-arrival")
    }
}
