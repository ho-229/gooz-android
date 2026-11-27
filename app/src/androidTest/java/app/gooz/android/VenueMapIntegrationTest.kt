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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.Account
import app.gooz.android.data.Platform
import app.gooz.android.map.VenueMapScreen
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import java.time.Instant
import kotlin.math.*
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

@RunWith(AndroidJUnit4::class)
class VenueMapIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun nativeMap(): MapLibreMap {
        var result: MapLibreMap? = null
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Read the rendered native map for assertions"
            override fun perform(controller: UiController, view: View) { (view as MapView).getMapAsync { result = it } }
        })
        return checkNotNull(result)
    }
    private fun <T> main(block: () -> T): T {
        var value: T? = null
        instrumentation.runOnMainSync { value = block() }
        @Suppress("UNCHECKED_CAST") return value as T
    }
    private fun screenshot(name: String) {
        compose.waitForIdle()
        // Native label fading is independent of Compose's idling resources.
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Wait for native map labels to finish fading"
            override fun perform(controller: UiController, view: View) { controller.loopMainThreadForAtLeast(700) }
        })
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val file = File(context.getExternalFilesDir("test-artifacts"), name)
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    @Test fun rendersOfflineVectorsLinksProfilesAndRestoresCamera() {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val now = Instant.parse("2025-12-01T00:00:00Z")
        val profiles = Platform.entries.map { platform -> testProfile(Account(platform, "1", null,
            "测试画师 ${platform.label}", "C108 1日目 東A01a", now, now, setOf("test"))) }
        val restoration = StateRestorationTester(compose)
        restoration.setContent { GoozTheme { VenueMapScreen(profiles, null, null, {}, {}, packageKey = "c108") } }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("venue-map").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(15_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithText("2 位画师有线索").assertExists()
        var map = nativeMap()
        compose.waitUntil(15_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "hall-fill").size >= 10 } }
        compose.waitUntil(15_000) { main {
            map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "hall-labels").map { it.getStringProperty("id") }.toSet()
                .containsAll(setOf("east7", "east8", "west", "south"))
        } }
        screenshot("map-overview.png")
        if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performTextInput("国际展示场")
        compose.onNodeWithTag("map-search-list").performScrollToNode(hasTestTag("map-place-station-kokusai"))
        compose.onNodeWithTag("map-place-station-kokusai").performClick()
        compose.onNodeWithTag("selected-place").assertTextEquals("国际展示场站")
        compose.onNodeWithTag("map-search").assertDoesNotExist()
        compose.onNodeWithTag("booth-search-toggle").assertDoesNotExist()
        compose.waitUntil(10_000) { main { abs(map.cameraPosition.target!!.latitude - 35.634443) < .00001 } }
        screenshot("map-station.png")
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-focus-south").performScrollTo().performClick()
        val south = fixtureVenue("c108").placesById.getValue("south")
        compose.waitUntil(10_000) { main { abs(map.cameraPosition.target!!.latitude - south.point.y) < .001 } }
        screenshot("map-south.png")
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-connections").performScrollTo().performClick()
        compose.waitUntil(5_000) { main { map.style!!.getLayer("connection-lines")!!.visibility.value == "none" } }
        compose.onNodeWithTag("map-connections").performClick()
        compose.onNodeWithTag("map-focus-campus").performScrollTo().performClick()
        if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performTextReplacement("测试画师")
        compose.waitUntil(10_000) { runCatching {
            compose.onNodeWithTag("map-search-list").performScrollToNode(hasTestTag("map-result-東A-01"))
        }.isSuccess }
        compose.onNodeWithTag("map-result-東A-01").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("selected-table").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("東A-01")
        compose.onNodeWithText("测试画师 X").assertExists()
        compose.onNodeWithText("测试画师 Pixiv").assertExists()
        map = nativeMap()
        val venue = fixtureVenue("c108")
        val center = venue.byId.getValue("東A-01").center
        val point = LatLng(center.y, center.x)
        compose.waitUntil(15_000) { main {
            map.queryRenderedFeatures(map.projection.toScreenLocation(point), "table-fill").any { it.getStringProperty("id") == "東A-01" }
                && abs(map.cameraPosition.zoom - 20.0) < .1
        } }
        assertFalse(main { map.style!!.json.contains("https://") })
        screenshot("map-selected.png")
        val adjacent = venue.byId.getValue("東A-02").center
        val nextPoint = LatLng(adjacent.y, adjacent.x)
        // At booth scale the A-01 avatar can cover A-02. Tap a visible table face.
        main { map.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(nextPoint, 22.0)) }
        compose.waitUntil(10_000) { main {
            val pointOnMap = map.projection.toScreenLocation(nextPoint)
            map.queryRenderedFeatures(pointOnMap, "followed-avatar-markers").isEmpty() &&
                map.queryRenderedFeatures(pointOnMap, "table-fill").any { it.getStringProperty("id") == "東A-02" }
        } }
        val hit = main { map.projection.toScreenLocation(nextPoint) }
        compose.onNodeWithTag("venue-map").performTouchInput { click(Offset(hit.x, hit.y)) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("selected-table") and hasContentDescription("東A-02")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("東A-02")
        // Save the final view once the selection camera animation has completed.
        compose.waitUntil(10_000) { main { kotlin.math.abs(map.cameraPosition.zoom - 20.0) < .001 } }
        screenshot("map-adjacent-selected.png")
        // Recreate the composition and native view, including lifecycle disposal.
        restoration.emulateSavedInstanceStateRestore()
        compose.waitUntil(15_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        map = nativeMap()
        compose.waitUntil(10_000) { main { abs(map.cameraPosition.zoom - 20.0) < .1 } }
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals("東A-02")
        // Double-tap is the native zoom gesture; no redundant zoom buttons overlay the map.
        val zoomPoint = main { map.projection.toScreenLocation(point) }
        compose.onNodeWithTag("venue-map").performTouchInput { doubleClick(Offset(zoomPoint.x, zoomPoint.y)) }
        compose.waitUntil(10_000) { main { abs(map.cameraPosition.zoom - 21.0) < .01 } }
        val longitude = main { map.cameraPosition.target!!.longitude }
        // Supply finger pressure explicitly: zero-pressure synthetic moves are
        // rejected by MapLibre's pressure guard on API 37.
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Drag the map with a touchscreen finger"
            override fun perform(controller: UiController, view: View) {
                val location = IntArray(2).also(view::getLocationOnScreen)
                val downTime = SystemClock.uptimeMillis()
                for (step in 0..21) {
                    val action = when (step) { 0 -> MotionEvent.ACTION_DOWN; 21 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
                    val padding = map.cameraPosition.padding!!
                    val x = location[0] + padding[0].toFloat() + (view.width - padding[0].toFloat()) * (.15f + .2f * minOf(step, 20) / 20f)
                    val y = location[1] + (view.height - padding[3].toFloat()) * .5f
                    val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y,
                        if (step == 21) 0f else 1f, 1f, 0, 1f, 1f, 0, 0)
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    try { check(controller.injectMotionEvent(event)) } finally { event.recycle() }
                    controller.loopMainThreadForAtLeast(16)
                }
            }
        })
        compose.waitUntil(10_000) { main { abs(map.cameraPosition.target!!.longitude - longitude) > 0.00001 } }
        compose.onNodeWithTag("booth-close").assertIsDisplayed().performClick()
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-focus-east1").performScrollTo().performClick()
        // Expand the visible map so the hall fit reaches the table-detail zoom.
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) compose.onNodeWithTag("drawer-toggle").performClick()
        compose.waitUntil(10_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "table-fill").size > 50 } }
        screenshot("map-east1.png")
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-day-2").performClick()
        if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performTextReplacement("N-01")
        compose.waitUntil(10_000) { runCatching {
            compose.onNodeWithTag("map-search-list").performScrollToNode(hasText("没有匹配结果，试试其他关键词。"))
        }.isSuccess }
        compose.onAllNodesWithTag("map-result-東N-01").assertCountEquals(0)
    }

    @Test fun c108TablesRenderInEveryCircleHallAndRespectFloorSelection() {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        compose.setContent { GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108") } }
        compose.waitUntil(20_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        val venue = fixtureVenue("c108")
        val map = nativeMap()
        listOf("東イ-30", "東セ-24", "東ヨ-54", "東W-48", "西め-01", "西あ-01", "南a-33", "南a-01").forEach { id ->
            compose.onNodeWithTag("drawer-search").performClick()
            if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
            compose.onNodeWithTag("map-search").performTextReplacement(id)
            compose.waitUntil(10_000) { runCatching {
                compose.onNodeWithTag("map-search-list").performScrollToNode(hasTestTag("map-result-$id"))
            }.isSuccess }
            compose.onNodeWithTag("map-result-$id").performClick()
            compose.onNodeWithTag("selected-table").assertContentDescriptionEquals(id)
            val table = venue.byId.getValue(id)
            compose.waitUntil(15_000) { main {
                map.queryRenderedFeatures(map.projection.toScreenLocation(LatLng(table.center.y, table.center.x)), "table-fill")
                    .any { it.getStringProperty("id") == id }
            } }
            if (table.routingArea.orEmpty().startsWith("west") || table.routingArea.orEmpty().startsWith("south")) {
                compose.waitUntil(10_000) { compose.onAllNodesWithTag("indoor-floor-4F").fetchSemanticsNodes().isNotEmpty() }
            }
            screenshot("c108-${table.routingArea}-${compose.activity.resources.configuration.orientation}.png")
        }
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("indoor-floor-4F").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("indoor-floor-4F").performClick()
        compose.waitUntil(5_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "table-fill").isEmpty() } }
        compose.onNodeWithTag("indoor-floor-1F").performClick()
        compose.waitUntil(5_000) { main { map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "table-fill").isNotEmpty() } }
    }
}
