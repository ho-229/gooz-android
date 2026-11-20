package app.gooz.android

import app.gooz.android.data.VisitPriority
import app.gooz.android.data.TourPlan

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.map.*
import app.gooz.android.ui.theme.GoozTheme
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class MapChromeIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val portrait get() = compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    private fun native(block: (MapLibreMap) -> Unit) {
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Wait for the map layout and inspect the native camera"
            override fun perform(controller: UiController, view: View) {
                controller.loopMainThreadForAtLeast(700)
                (view as MapView).getMapAsync(block)
            }
        })
    }
    private fun shot(name: String) {
        native { }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$name-${compose.activity.resources.configuration.orientation}.png")
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun stableOverview(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.mainClock.advanceTimeBy(500)
        var baseline: DoubleArray? = null
        native { map -> baseline = map.cameraPosition.let { doubleArrayOf(it.zoom, it.target!!.latitude, it.target!!.longitude) + it.padding!! } }
        repeat(5) {
            compose.onNodeWithTag(tag).performClick()
        compose.mainClock.advanceTimeBy(500)
            native { map ->
                val camera = map.cameraPosition
                assertArrayEquals("Repeated overview must not accumulate insets or zoom out", baseline,
                    doubleArrayOf(camera.zoom, camera.target!!.latitude, camera.target!!.longitude) + camera.padding!!, .00001)
            }
        }
    }

    @Test fun tabsStaySelectedControlsDoNotOverlapAndRecenterIsIdempotent() {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { !portrait }
        }
        androidx.test.espresso.IdlingPolicies.setMasterPolicyTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        val prefs = instrumentation.targetContext.getSharedPreferences("map-chrome-only", 0)
        val initial = TourPlan(fixtureVenue("c108").admissions.single { it.id == "EARLY_EAST" }.nodeId).chooseAdmission(fixtureVenue("c108").admissions.single { it.id == "EARLY_EAST" }).add("東W-48").add("東A-01").add("東W-47")
            .priority("東W-48", VisitPriority.MUST).priority("東W-47", VisitPriority.OPTIONAL)
        prefs.edit().clear().putString("C108-1", initial.encode()).commit()
        compose.setContent { CompositionLocalProvider(LocalTourPreferences provides prefs) { GoozTheme {
            VenueMapScreen(emptyList(), null, 1, {}, {}, followingContent = { Text("关注列表", Modifier.testTag("test-following")) })
        } } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-tour").assertIsSelected()
        val tabs = listOf("tour", "search", "following").map { compose.onNodeWithTag("drawer-$it").assertIsDisplayed().fetchSemanticsNode().boundsInWindow }
        assertEquals(tabs[0].width, tabs[1].width, 1f)
        assertEquals(tabs[1].width, tabs[2].width, 1f)
        assertEquals(tabs[0].center.y, tabs[2].center.y, 1f)
        assertEquals(tabs[1].left - tabs[0].right, tabs[2].left - tabs[1].right, 1f)
        assertFalse(SemanticsProperties.Text in compose.onNodeWithTag("drawer-toggle").fetchSemanticsNode().config)
        if (portrait) compose.onNodeWithTag("drawer-toggle").assertHeightIsEqualTo(20.dp)
        listOf("放大", "缩小", "回正").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        shot("map-chrome-peek")
        compose.waitUntil(15_000) {
            var buildings = 0
            native { buildings = it.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "building").size }
            buildings > 0
        }
        native { map ->
            assertNotNull("Offline vector tiles must be attached", map.style?.getSource("openmaptiles"))
            assertNull("Old flattened GeoJSON must not cover the new basemap", map.style?.getSource("campus"))
        }
        if (portrait) listOf("search", "following", "tour").forEach { tab ->
            compose.onNodeWithTag("drawer-$tab").performClick().assertIsSelected()
            compose.onNodeWithTag("drawer-toggle").performClick()
            listOf("tour", "search", "following").forEach { compose.onNodeWithTag("drawer-$it").assertIsDisplayed().assertHeightIsEqualTo(48.dp) }
            compose.onNodeWithTag("drawer-toolbar").assertIsNotDisplayed()
            compose.onNodeWithTag("booth-search-toggle").assertIsNotDisplayed()
            shot("map-chrome-collapsed-$tab")
        }
        val compassDescription = instrumentation.targetContext.getString(org.maplibre.android.R.string.maplibre_compassContentDescription)
        native { it.moveCamera(CameraUpdateFactory.bearingTo(45.0)) }
        native { }
        val event = compose.onNodeWithTag("map-event").fetchSemanticsNode().boundsInWindow
        var compassCenter = Offset.Zero
        onView(withContentDescription(compassDescription)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isDisplayed()
            override fun getDescription() = "Verify the native compass is clear of the event badge"
            override fun perform(controller: UiController, view: View) {
                // CompassView rotates. Its transformed top-left plus half its size
                // (Espresso's default click location) is not its visual centre.
                val parent = view.parent as View
                val p = IntArray(2).also(parent::getLocationInWindow)
                compassCenter = Offset(view.x + view.width / 2f, view.y + view.height / 2f)
                assertFalse(RectF.intersects(RectF(event.left, event.top, event.right, event.bottom),
                    RectF(p[0] + view.x, p[1] + view.y, p[0] + view.x + view.width, p[1] + view.y + view.height)))
            }
        })
        compose.onNodeWithTag("venue-map").performTouchInput { click(compassCenter) }
        shot("map-chrome-compass-reset")
        native {
            val bearing = it.cameraPosition.bearing
            assertTrue("Compass must reset north; bearing=$bearing", abs((bearing + 180) % 360 - 180) < .01)
        }

        compose.onNodeWithTag("drawer-search").performClick().assertIsSelected()
        if (compose.onAllNodesWithTag("map-search").fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag("booth-search-toggle").performClick()
        compose.onNodeWithTag("map-search").performTextInput("W-48")
        compose.waitUntil(10_000) { runCatching {
            compose.onNodeWithTag("map-search-list").performScrollToNode(hasTestTag("map-result-東W-48"))
        }.isSuccess }
        compose.onNodeWithTag("map-result-東W-48").performClick()
        compose.onNodeWithTag("drawer-search").assertIsSelected()
        compose.onNodeWithTag("booth-close").performScrollTo().performClick()
        compose.onNodeWithTag("map-search").assertExists()
        compose.onNodeWithTag("drawer-search").performClick().assertIsSelected()
        compose.onNodeWithTag("map-search").assertExists()
        compose.onNodeWithTag("drawer-following").performClick().assertIsSelected()
        compose.onNodeWithTag("test-following").assertExists()
        compose.onNodeWithTag("drawer-tour").performClick().assertIsSelected()
        compose.onNodeWithTag("tour-panel").performScrollToNode(hasTestTag("tour-stop-東W-48"))
        shot("map-chrome-itinerary")
        if (portrait) compose.onNodeWithTag("drawer-toggle").performClick()
        compose.onNodeWithTag("tour-overview").assertDoesNotExist()
        if (portrait) compose.onNodeWithTag("drawer-toggle").performClick()
        compose.onNodeWithTag("tour-panel").performScrollToNode(hasTestTag("tour-start"))
        // Freeze the test animation clock while starting the continuously updating mock.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("tour-start").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() }
        if (portrait) compose.onNodeWithTag("drawer-toggle").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("simulation-pause").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(500)
        if (portrait) compose.onNodeWithTag("drawer-toggle").performClick()
        compose.mainClock.advanceTimeBy(500)
        stableOverview("navigation-recenter")
        compose.onNodeWithTag("navigation-recenter").performClick()
        stableOverview("navigation-recenter")
        shot("map-chrome-navigation-overview")
    }
}
