package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.data.TourPlan
import app.gooz.android.data.VisitPriority
import app.gooz.android.data.VisitStatus
import app.gooz.android.map.*
import app.gooz.android.map.routing.*
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point

@RunWith(AndroidJUnit4::class)
class TourEditingIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun scroll(tag: String) { compose.onNodeWithTag("tour-panel").performScrollToNode(hasTestTag(tag)) }
    private fun shot(name: String) {
        compose.waitForIdle()
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(context.getExternalFilesDir("test-artifacts"), "$name-${compose.activity.resources.configuration.orientation}.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }; bitmap.recycle()
    }
    @Test fun sharedDateSelectorHistoryAndCurrentPositionDriveTour() {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val prefs = context.getSharedPreferences("tour-editing-only", 0)
        val initial = TourPlan("entrance@2F").add("東W-47").add("東A-01").add("東W-48")
        prefs.edit().clear().putString("C108-1", initial.encode()).commit()
        fun plan() = TourPlan.decode(prefs.getString("C108-1", "").orEmpty())
        var location by mutableStateOf<TourLocation?>(null)
        val restore = StateRestorationTester(compose)
        restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = { state, _ ->
                androidx.compose.runtime.LaunchedEffect(location) { state.fix = location?.let { NavigationFix(it.point, it.level, 0.0, android.os.SystemClock.elapsedRealtime()) } }
            }) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-tour").performClick()
        compose.onNodeWithTag("tour-entries").assertIsDisplayed()
        compose.onNodeWithTag("tour-admission-EARLY_EAST").performScrollTo().performClick()
        compose.waitUntil(5_000) { plan().entryId == fixtureVenue("c108").admissions.single { it.id == "EARLY_EAST" }.nodeId }
        compose.onNodeWithTag("tour-undo").assertIsNotEnabled()
        compose.onNodeWithText("按就近排序").assertDoesNotExist()
        compose.onNodeWithTag("tour-add-options").assertDoesNotExist()
        shot("tour-flat-entries")
        scroll("tour-stop-東W-47")
        compose.onNodeWithContentDescription("移除 東W-47").performClick()
        compose.waitUntil(5_000) { plan().stops.size == 2 }
        compose.onNodeWithTag("tour-undo").performClick()
        compose.waitUntil(5_000) { plan().stops.size == 3 }
        compose.onNodeWithTag("tour-redo").performClick()
        compose.waitUntil(5_000) { plan().stops.size == 2 }
        compose.onNodeWithTag("tour-undo").performClick()
        scroll("tour-stop-東W-47")
        compose.onNodeWithTag("tour-inspect-東W-47").performClick()
        compose.onNodeWithTag("booth-priority-東W-47-MUST").performScrollTo().performClick()
        compose.onNodeWithTag("drawer-tour").performClick()
        scroll("tour-stop-東W-47")
        compose.onNodeWithTag("tour-visited-東W-47").performClick()
        compose.waitUntil(5_000) { plan().stops.first().status == VisitStatus.VISITED }
        compose.onNodeWithTag("tour-undo").performClick()
        compose.waitUntil(5_000) { plan().stops.first().status == VisitStatus.PENDING }
        assertEquals(VisitPriority.MUST, plan().stops.first().priority)
        compose.onNodeWithTag("map-options").performClick(); compose.onNodeWithTag("map-day-2").performClick()
        compose.onNodeWithTag("tour-undo").assertDoesNotExist()
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("map-options").assertTextContains("第 2 天", substring = true).performClick()
        compose.onNodeWithTag("map-day-1").performClick()
        compose.onNodeWithTag("drawer-tour").performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-tour").performClick()
        compose.onNodeWithTag("tour-redo").assertIsEnabled()
        val venue = fixtureVenue("c108")
        val navigator = VenueNavigator.parse(context.assets.open("maps/packages/c108/navigation.json").bufferedReader().use { it.readText() }, venue)
        val geometry = RouteGeometry.parse(context.assets.open("maps/packages/c108/routing-draft.json").bufferedReader().use { it.readText() }, venue)
        val at = geometry.between(navigator, "east7@1F", "東W-48", 1).destination.point
        compose.runOnUiThread { location = TourLocation(at, "1F") }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tour-current-location").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tour-entries").assertDoesNotExist()
        shot("tour-at-venue")
        scroll("tour-start")
        compose.waitUntil(20_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        startAndPause()
        assertPosition(at)
        shot("tour-location-navigation")
        compose.onNodeWithTag("navigation-end").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("guide-confirm-end").performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = true
        // Starting the same destination again must not reuse the previous fix's route.
        val moved = geometry.between(navigator, "east7@1F", "東A-01", 1).destination.point
        compose.runOnUiThread { location = TourLocation(moved, "1F") }
        scroll("tour-start")
        compose.waitUntil(20_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        startAndPause()
        assertPosition(moved)
    }
    private fun startAndPause() {
        // A continuously updating position does not become idle. Settle the drawer
        // explicitly and pause via semantics before checking the initial fix.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("tour-start").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(500)
    }
    private fun assertPosition(at: PlanPoint) {
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Navigation must start at the current fix, not the entrance"
            override fun perform(controller: UiController, view: View) {
                controller.loopMainThreadForAtLeast(500)
                (view as MapView).getMapAsync { map ->
                    val point = map.style!!.getSourceAs<GeoJsonSource>("guide-position")!!.querySourceFeatures(null).first().geometry() as Point
                    assertTrue(at.distanceTo(PlanPoint(point.longitude(), point.latitude())) < 8)
                }
            }
        })
    }
}
