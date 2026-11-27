package app.gooz.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import app.gooz.android.map.*
import app.gooz.android.map.position.*
import app.gooz.android.map.routing.NavigationFix
import app.gooz.android.map.routing.RouteProgress
import app.gooz.android.ui.LocalPlannerPreferences
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SignPhotoFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun disablingPreciseLocationAtTheVenueStillAllowsTourGuidance() {
        val context = compose.activity
        val prefs = context.getSharedPreferences("approximate-tour-test", 0)
        val venue = fixtureVenue("c108")
        val plan = app.gooz.android.data.TourPlan().add("東W-48")
        prefs.edit().clear().putString("C108-1", plan.encode()).commit()
        val start = venue.tables.first { it.routingArea == venue.byId.getValue("東W-48").routingArea && it.id != "東W-48" }
        val inside = NavigationFix(start.center, start.level, 0.0, android.os.SystemClock.elapsedRealtime())
        lateinit var position: PositionState
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = { state, _ ->
                position = state
                androidx.compose.runtime.LaunchedEffect(state) {
                    state.select(PositionMode.DEVICE)
                    state.fix = inside
                }
            })
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        if (context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT)
            compose.onNodeWithTag("drawer-toggle").performClick()
        compose.onNodeWithTag("tour-panel").performScrollToNode(hasTestTag("tour-start"))
        compose.runOnIdle {
            position.fix = null
            position.message = R.string.pos_low
            position.measurement = inside.copy(point = PlanPoint(0.0, 0.0), accuracyMetres = 2000.0)
        }
        compose.onNodeWithTag("tour-start").assertIsNotEnabled()
        compose.onNodeWithTag("position-calibrate").assertDoesNotExist()
        // A coarse estimate centred just beyond the map can still overlap it.
        compose.runOnIdle {
            position.measurement = inside.copy(point = PlanPoint(venue.bounds[2] + .001, inside.point.y), accuracyMetres = 2000.0)
        }
        compose.onNodeWithText(context.getString(R.string.pos_verify_origin)).assertIsEnabled()
        compose.runOnIdle { position.measurement = inside.copy(accuracyMetres = 2000.0) }
        compose.waitUntil(20_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tour-start").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("navigation-end").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("navigation-end").assertExists()
        compose.runOnIdle { assertNull(position.fix) }
    }

    @Test fun previewDeliversLiveFramesToRecognition() {
        val context = compose.activity
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(context.packageName, android.Manifest.permission.CAMERA)
        val frames = java.util.concurrent.atomic.AtomicInteger()
        val failed = java.util.concurrent.atomic.AtomicBoolean()
        compose.setContent { SignCamera({ frames.incrementAndGet() }, { failed.set(true) }) }
        compose.waitUntil(30_000) { frames.get() >= 2 || failed.get() }
        assertFalse("Live camera or text recognition failed", failed.get())
    }

    @Test fun stableUniqueSignCalibratesAutomaticallyAndMultipleMatchesOfferAChoice() {
        val context = compose.activity
        val venue = loadVenue(context, "c109", "en")
        val east = venue.navigator.nodes.single { it.id == "east1@1F" }
        val west = venue.navigator.nodes.single { it.id == "west1@1F" }
        lateinit var emit: (List<String>) -> Unit
        val located = mutableListOf<String>()
        compose.setContent {
            ArNavigationView(androidx.compose.runtime.remember { ArViewport() }, null, RouteProgress(), null,
                cameraOnly = true, matchSigns = { signCandidates(it, venue.navigator.nodes, venue.map, 1) },
                onLocated = { located += it.id }, fallbackCamera = { lines, _ -> emit = lines }) {}
        }
        compose.runOnIdle {
            emit(listOf("東１ホール"))
            assertTrue(located.isEmpty())
            repeat(3) { emit(listOf("東１ホール")) }
            assertEquals(listOf(east.id), located)
            repeat(2) { emit(listOf("東１ホール", "西１ホール")) }
            assertEquals(listOf(east.id), located)
        }
        val choice = hasClickAction() and hasText(west.name.raw!!, substring = true)
        compose.onNode(choice).performClick()
        compose.onNode(choice).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.ar_return_map)).assertIsDisplayed()
        compose.runOnIdle {
            emit(listOf("東１ホール", "西１ホール"))
            assertEquals(listOf(east.id, west.id), located)
        }
    }
}
