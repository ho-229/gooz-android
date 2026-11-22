package app.gooz.android

import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.TourPlan
import app.gooz.android.data.TourStop
import app.gooz.android.map.*
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView

@RunWith(AndroidJUnit4::class)
class NavigationLayoutTest {
    private val device = TestPositionFeed()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(context.getExternalFilesDir("test-artifacts"), "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
    }

    @Test fun onlyStopsScrollAndCollapsingPinsCurrentStop() {
        val prefs = context.getSharedPreferences("navigation-layout-only", 0)
        val stops = (1..12).map { TourStop("南t-${it.toString().padStart(2, '0')}") }
        val plan = TourPlan(stops = stops).chooseAdmission(fixtureVenue("c108").admissions.single { it.id == "AM_WEST" })
        prefs.edit().clear().putString("C109-1", plan.encode()).commit()
        compose.setContent {
            CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
                GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c109", devicePosition = device::Connect) }
            }
        }
        compose.waitUntil(30_000) { compose.onAllNodes(hasTestTag("venue-map") and SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, compose.activity.getString(R.string.text_map_ready))).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-tour").performClick()
        compose.onNodeWithTag("tour-panel").performScrollToNode(hasTestTag("tour-start"))
        compose.waitUntil(30_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tour-start").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("app-settings").assertDoesNotExist()
        compose.onNodeWithTag("tour-inspect-${stops.first().tableId}").assertIsDisplayed()
        shot("navigation-pinned")

        // A floor selector is useful over the exposed map, but must disappear under a full drawer.
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Pan the native map to stop following"
            override fun perform(controller: UiController, view: View) {
                val origin = IntArray(2).also(view::getLocationOnScreen)
                val down = android.os.SystemClock.uptimeMillis()
                for (step in 0..21) {
                    val action = when (step) { 0 -> android.view.MotionEvent.ACTION_DOWN; 21 -> android.view.MotionEvent.ACTION_UP; else -> android.view.MotionEvent.ACTION_MOVE }
                    val event = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action,
                        origin[0] + view.width * (.2f + .3f * minOf(step, 20) / 20f), origin[1] + view.height * .35f,
                        if (step == 21) 0f else 1f, 1f, 0, 1f, 1f, 0, 0)
                    event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try { check(controller.injectMotionEvent(event)) } finally { event.recycle() }
                    controller.loopMainThreadForAtLeast(16)
                }
            }
        })
        compose.onNodeWithTag("navigation-recenter").assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, context.getString(R.string.text_not_following)))
        val building = loadVenue(context, "c109", "zh").indoor.buildings.first { it.id.contains("west") }
        val center = LatLng(building.polygon.map { it.y }.average(), building.polygon.map { it.x }.average())
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Show the West building floor selector"
            override fun perform(controller: UiController, view: View) {
                (view as MapView).getMapAsync { it.moveCamera(CameraUpdateFactory.newLatLngZoom(center, 18.0)) }
                controller.loopMainThreadForAtLeast(800)
            }
        })
        shot("navigation-floor-browsing")
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("indoor-floor-picker").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-toggle").performClick()
        compose.onNodeWithTag("indoor-floor-picker").assertDoesNotExist()
        val header = compose.onNodeWithTag("tour-navigation-summary").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("tour-navigation-list").performScrollToIndex(11)
        assertEquals(header, compose.onNodeWithTag("tour-navigation-summary").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("tour-inspect-${stops.last().tableId}").assertIsDisplayed()
        shot("navigation-expanded-scrolled")
        compose.onNodeWithTag("drawer-toggle").performClick()
        compose.onNodeWithTag("tour-inspect-${stops.first().tableId}").assertIsDisplayed()
        compose.onNodeWithTag("indoor-floor-picker").assertIsDisplayed()
        compose.onNodeWithTag("navigation-end").performClick()
        compose.onNodeWithTag("guide-confirm-end").assertIsDisplayed()
        shot("navigation-end-dialog")
        compose.onNodeWithTag("guide-confirm-end").performClick()
        compose.onNodeWithTag("app-settings").assertExists()
        assertEquals(stops, TourPlan.decode(prefs.getString("C109-1", "").orEmpty()).stops)
    }
}
