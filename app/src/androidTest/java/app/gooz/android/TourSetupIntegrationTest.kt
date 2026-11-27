package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.*
import app.gooz.android.map.*
import app.gooz.android.map.position.PositionMode
import app.gooz.android.map.routing.NavigationFix
import app.gooz.android.map.routing.TourLocation
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import java.time.Instant
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.MapView

@RunWith(AndroidJUnit4::class)
class TourSetupIntegrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun scroll(tag: String) = compose.onNodeWithTag("tour-panel").performScrollToNode(hasTestTag(tag))
    private fun shot(name: String, waitForMap: Boolean = true) {
        compose.waitForIdle()
        if (waitForMap) onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Wait for native map labels and drawer layout"
            override fun perform(controller: UiController, view: View) { controller.loopMainThreadForAtLeast(1_200) }
        })
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        File(context.getExternalFilesDir("test-artifacts"), "$name-${compose.activity.resources.configuration.orientation}.png")
            .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun profile(id: Int, bio: String) = testProfile(Account(Platform.X, "$id", "artist$id",
        "Artist $id", bio, Instant.EPOCH, Instant.EPOCH, setOf("test")))

    @Test fun remoteTicketPreviewBecomesLiveTourFromCurrentPosition() {
        val device = TestPositionFeed()
        val prefs = context.getSharedPreferences("tour-coverage-test", 0)
        val venue = fixtureVenue("c108")
        val tour = TourPlan().add("東W-48")
        prefs.edit().putString("C108-1", tour.encode()).commit()
        device.at(PlanPoint(139.70, 35.69), "1F")
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect)
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
            compose.onNodeWithTag("drawer-toggle").performClick()
        scroll("tour-admission-AM_EAST")
        compose.onNodeWithTag("tour-admission-AM_EAST").performClick()
        scroll("tour-start")
        compose.onNodeWithTag("tour-start").assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.nav_outside_coverage)).assertExists()
        device.at(PlanPoint(venue.bounds[0], venue.bounds[1]), "1F")
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tour-entries").assertDoesNotExist()
        compose.onNodeWithTag("tour-start").performClick()
        compose.waitUntil(10_000) { compose.onNodeWithTag("navigation-end").isDisplayed() }
    }

    @Test fun emptyPreparationLeadsToFollowingAndBoothsThenGeneratesFromCurrentLocation() {
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val prefs = context.getSharedPreferences("tour-setup-only", 0)
        prefs.edit().clear().commit()
        var profiles by mutableStateOf(emptyList<AccountProfile>())
        var location by mutableStateOf<TourLocation?>(null)
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(profiles, null, 1, {}, {}, packageKey = "c109", devicePosition = { state, _ ->
                androidx.compose.runtime.LaunchedEffect(location) { state.select(PositionMode.DEVICE); state.fix = location?.let { NavigationFix(it.point, it.level, 0.0, android.os.SystemClock.elapsedRealtime()) } }
            }, followingContent = { Text("Following fixture") }) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        shot("tour-setup-peek")
        compose.onNodeWithTag("drawer-tour").performClick()
        compose.onNodeWithTag("tour-start").assertDoesNotExist()
        compose.onNodeWithTag("tour-undo").assertDoesNotExist()
        compose.onNodeWithTag("tour-entries").assertDoesNotExist()
        scroll("tour-import-following")
        shot("tour-setup-empty")
        compose.onNodeWithTag("tour-import-following").performClick()
        compose.onNodeWithTag("drawer-following").assertIsSelected()
        compose.onNodeWithText("Following fixture").assertIsDisplayed()
        compose.runOnIdle { profiles = listOf(profile(1, "Illustrator")) }
        compose.onNodeWithTag("drawer-tour").performClick()
        scroll("tour-browse-booths")
        compose.onNodeWithTag("tour-browse-booths").performClick()
        compose.onNodeWithTag("drawer-search").assertIsSelected()

        compose.runOnIdle { profiles = listOf(profile(1, "C109 1日目 南t01a"), profile(2, "C109 東イ01a")) }
        compose.onNodeWithTag("drawer-tour").performClick()
        scroll("tour-generate")
        compose.onNodeWithTag("tour-generate").assertIsNotEnabled()
        compose.onNodeWithTag("tour-include-undated").assertExists()
        scroll("tour-admission-AM_WEST")
        compose.onNodeWithTag("tour-admission-AM_WEST").performClick()
        scroll("tour-generate")
        compose.onNodeWithTag("tour-generate").assertIsEnabled().performClick()
        compose.waitUntil(25_000) { TourPlan.decode(prefs.getString("C109-1", "").orEmpty()).stops.isNotEmpty() }
        // Previous-edition entrances really route, not just enable the button.
        assertEquals("admission-west@2F", TourPlan.decode(prefs.getString("C109-1", "").orEmpty()).entryId)
        shot("tour-setup-ready")
        compose.onNodeWithTag("map-options").performClick()
        shot("tour-map-options", waitForMap = false)
        compose.onNodeWithTag("map-focus-east1").performClick()
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
            compose.onNodeWithTag("drawer-toggle").performClick()
        shot("c109-aligned-east1")
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-focus-south").performClick()
        shot("c109-aligned-south")
        compose.onNodeWithTag("drawer-tour").performClick()
        assertEquals(listOf("南t-01"), TourPlan.decode(prefs.getString("C109-1", "").orEmpty()).stops.map { it.tableId })
        scroll("tour-start")
        compose.onNodeWithTag("tour-start").assertExists()
        compose.onNodeWithTag("tour-setup").assertDoesNotExist()
    }
}
