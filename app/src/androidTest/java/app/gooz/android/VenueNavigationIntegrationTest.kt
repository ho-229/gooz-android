package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.RectF
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.*
import app.gooz.android.map.VenueMapScreen
import app.gooz.android.map.position.*
import app.gooz.android.map.routing.*
import app.gooz.android.map.tour.navigationDistance
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.sources.GeoJsonSource

/** Exercises the actual map and simulated position source; never touches account storage. */
@RunWith(AndroidJUnit4::class)
class VenueNavigationIntegrationTest {
    private val device = TestPositionFeed()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val headings = MutableStateFlow(DeviceHeading(0.0, HeadingStatus.READY))
    private fun open(address: String? = "東A-01"): StateRestorationTester {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val prefs = instrumentation.targetContext.getSharedPreferences("venue-navigation-test", 0)
        prefs.edit().clear().commit()
        return StateRestorationTester(compose).also { restore ->
            restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs, LocalHeadingSource provides HeadingSource { headings }) { GoozTheme { VenueMapScreen(emptyList(), address, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) } } }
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
    @Test fun directionsStartOnTheFloorSelectedOnTheMap() {
        val context = compose.activity
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        lateinit var position: PositionState
        compose.setContent {
            VenueMapScreen(emptyList(), "東W-48", 1, {}, {}, packageKey = "c108", devicePosition = { state, _ -> position = state })
        }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        val toggle = compose.onNodeWithTag("drawer-toggle")
        val portrait = context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (portrait && compose.onAllNodesWithContentDescription(context.getString(R.string.text_collapse_panel)).fetchSemanticsNodes().isNotEmpty())
            toggle.performClick()
        val map = nativeMap()
        val south = fixtureVenue("c108").placesById.getValue("south").point
        main { map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(south.y, south.x), 18.0)) }
        compose.waitUntil(10_000) { compose.onNodeWithTag("indoor-floor-4F").isDisplayed() }
        compose.onNodeWithTag("indoor-floor-4F").performClick().assertIsSelected()
        if (portrait) toggle.performClick()
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(PositionMode.DEVICE, position.mode)
            assertEquals("4F", position.floor)
        }
    }

    @Test fun eastParkingGuidesToWalkwayThenToBooth() {
        val here = TourLocation(PlanPoint(139.7991, 35.6355), "1F")
        device.at(here.point, here.level)
        open("東W-48")
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        compose.onNodeWithTag("tour-entries").assertDoesNotExist()
        start()
        compose.onNodeWithTag("navigation-maneuver").assertTextEquals("按现场标识走到地图标出的步道")
        val pack = device.venue
        val path = TrackedRoute(pack.draft!!.fromLocation(pack.navigator, here, "東W-48", 1))
        device.walk(path, compose::waitForIdle)
        compose.waitUntil(15_000) { compose.onAllNodesWithText("已自动结束导航").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun arControlSitsBelowThePositionAndLeavesTheScreenWithIt() {
        device.atNode("east7@1F")
        open("東W-48")
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        start()
        val map = nativeMap()
        val mapTop = compose.onNodeWithTag("venue-map").fetchSemanticsNode().boundsInRoot.topLeft
        val density = compose.activity.resources.displayMetrics.density
        fun anchored(): Boolean {
            val button = compose.onAllNodesWithTag("position-calibrate").fetchSemanticsNodes().singleOrNull()
            val screen = main {
                val marker = map.style?.getSourceAs<GeoJsonSource>("guide-position")?.querySourceFeatures(null)
                    ?.firstOrNull()?.geometry() as? org.maplibre.geojson.Point
                marker?.let { map.projection.toScreenLocation(LatLng(it.latitude(), it.longitude())) }
            }
            if (screen == null || button == null) return false
            val center = button.boundsInRoot.center
            return kotlin.math.abs(center.x - mapTop.x - screen.x) <= 2 * density &&
                (center.y - mapTop.y - screen.y) / density in 28f..38f
        }
        compose.waitUntil(15_000) { anchored() }
        dragMap()
        val far = device.venue.map.placesById.getValue("south").point
        main { map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(far.y, far.x), 21.0)) }
        compose.waitUntil(5000) { compose.onAllNodesWithTag("position-calibrate").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("navigation-recenter").performClick()
        compose.waitUntil(10_000) { anchored() }
    }

    @Test fun singleBoothGuidanceSnapsMarkerAndReplansIndoors() {
        device.atNode("east7@1F")
        open("東W-48")
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        start()
        val pack = device.venue
        val geometry = requireNotNull(pack.draft)
        val entrance = geometry.node(pack.navigator.byId.getValue("east7@1F"))
        val path = TrackedRoute(geometry.fromLocation(pack.navigator, TourLocation(entrance.point, entrance.level), "東W-48", 1))
        val segment = path.segments.first { it.length > 6 && it.start < 30 }
        val middle = segment.a.interpolate(segment.b, .5)
        val east = (segment.b.x - segment.a.x) * longitudeScale(middle.y) / segment.length
        val north = (segment.b.y - segment.a.y) * 111320 / segment.length
        device.at(PlanPoint(middle.x + north * 3 / longitudeScale(middle.y), middle.y - east * 3 / 111320), segment.level)
        val map = nativeMap()
        compose.waitUntil(8_000) { main {
            val style = map.style ?: return@main false
            val marker = style.getSourceAs<GeoJsonSource>("guide-position")?.querySourceFeatures(null)?.firstOrNull()?.geometry() as? org.maplibre.geojson.Point
            marker != null && PlanPoint(marker.longitude(), marker.latitude()).distanceTo(middle) < 1.5 &&
                style.getSourceAs<GeoJsonSource>("guide-markers")!!.querySourceFeatures(null).none { !it.getBooleanProperty("target") }
        } }
        val away = geometry.node(pack.navigator.byId.getValue("west@1F"))
        repeat(3) { device.at(away.point, away.level); compose.waitForIdle() }
        val revised = TrackedRoute(geometry.fromLocation(pack.navigator, TourLocation(away.point, away.level), "東W-48", 1))
        val expected = app.gooz.android.i18n.Strings(compose.activity)[R.string.text_remaining, navigationDistance(revised.length)]
        compose.waitUntil(15_000) { remaining() == expected }
    }

    @Test fun continuousPositionAutoArrivesAndRestoreKeepsProgress() {
        val restore = open()
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        device.atNode("east7@1F")
        compose.waitForIdle()
        start()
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
        device.walk(device.guide("east7@1F", "東A-01", "east7@1F"), compose::waitForIdle)
        compose.waitUntil(25_000) { compose.onAllNodesWithText("已自动结束导航").fetchSemanticsNodes().isNotEmpty() }
        screenshot("automatic-arrival")
        compose.onNodeWithTag("navigation-end").performClick()
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("東A-01")
    }

    @Test fun floorTransitionFollowsReportedFloorAndEndingCanBeCancelled() {
        open(null)
        compose.onNodeWithTag("drawer-search").performClick()
        if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performTextInput("南馆")
        compose.onNodeWithTag("map-search-list").performScrollToNode(hasTestTag("map-place-south"))
        compose.onNodeWithTag("map-place-south").performClick()
        var map = nativeMap()
        val portrait = compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (portrait) compose.onNodeWithTag("drawer-toggle").performClick()
        val south = fixtureVenue("c108").placesById.getValue("south").point
        compose.waitForIdle()
        main { map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(south.y, south.x), 18.0)) }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("indoor-floor-4F").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(main { map.getStyle()!!.getSourceAs<GeoJsonSource>("indoor-transfers")!!.querySourceFeatures(null).isEmpty() })
        screenshot("no-route-no-transfers")
        if (portrait) compose.onNodeWithTag("drawer-toggle").performClick()
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        compose.onNodeWithTag("guide-target-south@4F").performScrollTo().performClick()
        device.atNode("south@1F")
        compose.waitForIdle()
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("guide-preview") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("guide-preview").performClick()
        start()
        map = nativeMap()
        compose.onNodeWithTag("navigation-maneuver").assertTextEquals("1F → 4F")
        compose.onNodeWithTag("confirm-transfer-floor").assertExists()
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
        compose.onNodeWithTag("confirm-transfer-floor").performClick()
        compose.onNodeWithTag("confirm-transfer-floor").assertDoesNotExist()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("已自动结束导航").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("navigation-end").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        map = nativeMap()
        compose.waitUntil(5_000) { main { map.getStyle()!!.getSourceAs<GeoJsonSource>("indoor-transfers")!!.querySourceFeatures(null).isEmpty() } }
    }

    @Test fun stationaryIndoorTransferShowsExitRouteWithoutChangingSelectedFloor() {
        open("東イ-14")
        compose.onNodeWithTag("map-navigate").performScrollTo().performClick()
        device.atNode("west@4F")
        compose.waitForIdle()
        start()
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
        device.atNode("east7@1F")
        compose.waitForIdle()
        start()
        val map = nativeMap()
        compose.waitUntil(5_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "guide-lines").isNotEmpty() } }
        assertTrue(main { map.getStyle()!!.getSourceAs<GeoJsonSource>("indoor-transfers")!!.querySourceFeatures(null).isEmpty() })
        screenshot("w48-straightened-route")
        device.walk(device.guide("east7@1F", "東W-48", "east7@1F"), compose::waitForIdle)
        compose.waitUntil(15_000) { compose.onAllNodesWithText("已自动结束导航").fetchSemanticsNodes().isNotEmpty() }
        screenshot("w48-arrival")
    }
}
