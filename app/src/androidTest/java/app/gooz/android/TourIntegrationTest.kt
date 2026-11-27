package app.gooz.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.RectF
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
import app.gooz.android.data.*
import app.gooz.android.map.*
import app.gooz.android.map.routing.*
import app.gooz.android.map.tour.navigationDistance
import app.gooz.android.ui.LocalPlannerPreferences
import app.gooz.android.ui.theme.GoozTheme
import java.io.File
import java.time.Instant
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

@RunWith(AndroidJUnit4::class)
class TourIntegrationTest {
    private val device = TestPositionFeed()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val prefs = instrumentation.targetContext.getSharedPreferences("tour-integration-only", 0)
    private fun plan() = TourPlan.decode(prefs.getString("C108-1", "").orEmpty())
    private fun native(block: (MapLibreMap) -> Unit) {
        onView(isAssignableFrom(MapView::class.java)).perform(object : ViewAction {
            override fun getConstraints(): Matcher<View> = isAssignableFrom(MapView::class.java)
            override fun getDescription() = "Check native map after camera and label animations"
            override fun perform(controller: UiController, view: View) {
                controller.loopMainThreadForAtLeast(700)
                (view as MapView).getMapAsync(block)
            }
        })
    }
    private fun assertPositionVisible() {
        val bounds = compose.onNodeWithTag("venue-map").fetchSemanticsNode().boundsInRoot
        val portrait = compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val drawer = compose.onNodeWithTag(if (portrait) "map-drawer" else "map-side-drawer").fetchSemanticsNode().boundsInRoot
        native { map ->
            val point = map.style!!.getSourceAs<GeoJsonSource>("guide-position")!!.querySourceFeatures(null).first().geometry() as Point
            val screen = map.projection.toScreenLocation(LatLng(point.latitude(), point.longitude()))
            val x = bounds.left + screen.x; val y = bounds.top + screen.y
            assertTrue("Position $x,$y must be within map $bounds, outside drawer $drawer", x in bounds.left..bounds.right && y in bounds.top..bounds.bottom &&
                if (portrait) y < drawer.top else x > drawer.right)
        }
    }
    private fun assertTourVisible() {
        val bounds = compose.onNodeWithTag("venue-map").fetchSemanticsNode().boundsInRoot
        val portrait = compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val drawer = compose.onNodeWithTag(if (portrait) "map-drawer" else "map-side-drawer").fetchSemanticsNode().boundsInRoot
        val venue = fixtureVenue("c108")
        native { map -> plan().stops.forEach { stop ->
            val point = venue.byId.getValue(stop.tableId).center
            val screen = map.projection.toScreenLocation(LatLng(point.y, point.x))
            val x = bounds.left + screen.x; val y = bounds.top + screen.y
            assertTrue("Stop ${stop.tableId} at $x,$y must be in visible map $bounds outside $drawer", x in bounds.left..bounds.right && y in bounds.top..bounds.bottom &&
                if (portrait) y < drawer.top else x > drawer.right)
        } }
    }
    private fun shot(name: String) {
        compose.waitForIdle()
        native { }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        val file = File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "$name-${compose.activity.resources.configuration.orientation}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
    private fun scrollTo(tag: String) { compose.onNodeWithTag("tour-panel").performScrollToNode(hasTestTag(tag)) }
    private fun assertOriginalTrailRemains(allWalked: Boolean = false) {
        fun asset(name: String) = instrumentation.targetContext.assets.open("maps/packages/c108/$name").bufferedReader().use { it.readText() }
        val venue = fixtureVenue("c108")
        val navigator = VenueNavigator.parse(asset("navigation.json"), venue)
        val draft = RouteGeometry.parse(asset("routing-draft.json"), venue)
        val origin = draft.node(navigator.byId.getValue("east7@1F")).point
        // Load the origin tile even when camera follow has moved to a later stop.
        native { it.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(origin.y, origin.x), 17.0)) }
        native { map ->
            val traces = map.style!!.getSourceAs<GeoJsonSource>("guide-traces")!!.querySourceFeatures(null)
            val walked = traces.filterNot { it.getBooleanProperty("active") }
            assertTrue("Previous legs must remain gray back to the original entry", walked.any { feature ->
                (feature.geometry() as LineString).coordinates().any { PlanPoint(it.longitude(), it.latitude()).distanceTo(origin) < 1.0 }
            })
            assertTrue("Retained history must actually be painted", map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "guide-context").isNotEmpty())
            if (allWalked) assertTrue("At the final stop the whole session becomes history", traces.none { it.getBooleanProperty("active") })
        }
    }
    @Test fun savedPreviewRestoresGeometryAndInvalidatesOnEditsOrMapChanges() {
        val pack = device.venue
        val planner = TourPlanner(pack.map, pack.navigator, requireNotNull(pack.draft))
        val strings = app.gooz.android.i18n.Strings(compose.activity)
        val directory = java.nio.file.Files.createTempDirectory(compose.activity.cacheDir.toPath(), "preview-test").toFile()
        fun load(plan: TourPlan, revision: String = "first") =
            requireNotNull(TourPreviewCache(directory, "c108", revision, strings).prepare(planner, plan, 1))

        try {
            val plan = TourPlan("west1@1F").add("東W-48").add("東W-47")
            val fresh = load(plan)
            val restored = load(plan)
            assertEquals(fresh.path.segments, restored.path.segments)
            assertEquals(fresh.path.route.steps.map { strings.resolve(it.instruction) },
                restored.path.route.steps.map { it.instruction.raw })
            val edited = plan.move("東W-47", -1)
            assertEquals(edited.stops.map { it.tableId }, load(edited).legs.map { it.route.destination.id })
            assertTrue(load(edited, "second").path.route.steps.any { it.instruction.raw == null })
            directory.listFiles()!!.single().writeText("{")
            assertEquals(restored.path.segments, load(plan).path.segments)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun tourFromEastParkingKeepsTicketEntranceAndAdvancesToNextBooth() {
        val pack = device.venue
        val here = TourLocation(PlanPoint(139.7991, 35.6355), "1F")
        val plan = TourPlan().chooseAdmission(pack.map.admissions.single { it.id == "AM_EAST" }).add("東W-48").add("東W-47")
        prefs.edit().clear().putString("C108-1", plan.encode()).commit()
        device.at(here.point, here.level)
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
            compose.onNodeWithTag("drawer-toggle").performClick()
        scrollTo("tour-start")
        compose.onNodeWithTag("tour-start").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("按现场标识走到地图标出的步道").fetchSemanticsNodes().isNotEmpty() }
        val path = pack.draft!!.fromLocation(pack.navigator, here, "東W-48", 1, plan.entryId)
        device.walk(TrackedRoute(path), compose::waitForIdle)
        compose.waitUntil(15_000) { this.plan().resumeId == "東W-48" }
    }

    @Test fun indoorDetourOnSecondLegReplansFromNewAisle() {
        val pack = device.venue
        val geometry = requireNotNull(pack.draft)
        val entrance = geometry.node(pack.navigator.byId.getValue("east7@1F"))
        val start = TourLocation(entrance.point, entrance.level)
        device.at(start.point, start.level)
        val itinerary = TourPlan().add("東W-48").add("東W-47")
        prefs.edit().clear().putString("C108-1", itinerary.encode()).commit()
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT)
            compose.onNodeWithTag("drawer-toggle").performClick()
        scrollTo("tour-start")
        compose.onNodeWithTag("tour-start").performClick()
        device.walk(TrackedRoute(geometry.fromLocation(pack.navigator, start, "東W-48", 1)), compose::waitForIdle)
        compose.waitUntil(15_000) { plan().resumeId == "東W-48" }
        repeat(3) { device.at(start.point, start.level); compose.waitForIdle() }
        val detour = TrackedRoute(geometry.fromLocation(pack.navigator, start, "東W-47", 1))
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText(app.gooz.android.i18n.Strings(compose.activity)[R.string.text_remaining, navigationDistance(detour.length)]).fetchSemanticsNodes().isNotEmpty()
        }
        device.walk(detour, compose::waitForIdle)
        compose.waitUntil(15_000) { plan().resumeId == "東W-47" }
    }

    @Test fun positioningContinuesWhileBrowsingAnotherTab() {
        device.atNode("entrance@2F")
        prefs.edit().clear().putString("C108-1", TourPlan("entrance@2F").add("東W-48").encode()).commit()
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) compose.onNodeWithTag("drawer-toggle").performClick()
        scrollTo("tour-start")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("tour-start").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() }
        var before: PlanPoint? = null
        fun point(map: MapLibreMap): PlanPoint {
            val p = map.style!!.getSourceAs<GeoJsonSource>("guide-position")!!.querySourceFeatures(null).first().geometry() as Point
            return PlanPoint(p.longitude(), p.latitude())
        }
        native { before = point(it) }
        compose.onNodeWithTag("drawer-following").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("打开关注列表").assertIsDisplayed()
        device.at(PlanPoint(before!!.x + .00003, before!!.y), "2F")
        compose.mainClock.advanceTimeBy(500)
        native { assertTrue("Location keeps advancing on the following tab", point(it).distanceTo(before!!) > .2) }
        compose.onNodeWithTag("drawer-search").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(500)
        compose.waitUntil(5_000) {
            compose.mainClock.advanceTimeBy(100)
            compose.onNodeWithTag("booth-search-toggle").isDisplayed()
        }
        compose.onNodeWithTag("booth-search-toggle").assertIsDisplayed()
        compose.onNodeWithTag("drawer-tour").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick) { it() }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("navigation-destination").assertTextContains("東W-48", substring = true)
    }

    @Test fun plazaRouteStaysVisibleWhileStationaryAndRestored() {
        device.atNode("plaza@1F")
        val initial = TourPlan("plaza@1F").add("東イ-14").add("東エ-38").add("東C-17")
        prefs.edit().clear().putString("C108-1", initial.encode()).commit()
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val restore = StateRestorationTester(compose)
        restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20_000) { compose.onAllNodes(hasReadyMap()).fetchSemanticsNodes().isNotEmpty() }
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) compose.onNodeWithTag("drawer-toggle").performClick()
        scrollTo("tour-start")
        native { }
        val startedAt = android.os.SystemClock.elapsedRealtime()
        compose.onNodeWithTag("tour-start").performClick()
        try { compose.waitUntil(20_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() } }
        catch (error: Throwable) { shot("stationary-start-failure"); compose.onRoot().printToLog("StationaryFailure"); throw error }
        val firstGuidanceMs = android.os.SystemClock.elapsedRealtime() - startedAt
        File(instrumentation.targetContext.getExternalFilesDir("test-artifacts"), "first-tour-start-${compose.activity.resources.configuration.orientation}.txt")
            .writeText("First guidance after click: $firstGuidanceMs ms\n")
        compose.onNodeWithTag("navigation-maneuver").assertTextEquals("1F → 2F")
        fun remaining() = compose.onNodeWithTag("navigation-remaining").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text]
        val paused = remaining()
        native { map -> map.moveCamera(CameraUpdateFactory.zoomTo(16.0)) }
        native { map -> assertTrue("Upcoming transfer survives overview zoom", map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "indoor-transfer-next").any { it.getStringProperty("id") == "plaza@1F" }) }
        compose.onNodeWithTag("navigation-recenter").performClick()
        fun assertRouteVisible() {
            compose.waitForIdle()
            native { map ->
                val traces = map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "guide-lines")
                assertTrue("The paused route must be painted without another location update", traces.isNotEmpty())
                assertTrue("The next-floor path must be distinguished from the current floor", traces.all { !it.getBooleanProperty("sameFloor") })
                assertTrue(map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "indoor-transfer-icons", "indoor-transfer-next").any { it.getStringProperty("id") == "plaza@1F" })
            }
            assertPositionVisible()
            assertEquals(paused, remaining())
            assertEquals(initial, plan())
        }
        assertRouteVisible()
        shot("stationary-plaza-navigation")
        // Restoring recreates the native style while the position source remains paused.
        restore.emulateSavedInstanceStateRestore()
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() }
        assertRouteVisible()
        compose.onNodeWithTag("navigation-overview").assertDoesNotExist()
        compose.onNodeWithTag("navigation-recenter").performClick()
        assertRouteVisible()
        shot("stationary-plaza-restored")
    }

    @Test fun wholeLoopRendersWithOrderedGradientWithoutAnOverviewMode() {
        device.atNode("east7@1F")
        val initial = TourPlan("east7@1F").add("東W-48").add("東A-01").add("東W-47").add("東A-02")
        prefs.edit().clear().putString("C108-1", initial.encode()).commit()
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(emptyList(), null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        native { map ->
            val traces = map.style!!.getSourceAs<GeoJsonSource>("guide-traces")!!.querySourceFeatures(null)
            assertTrue(traces.isNotEmpty())
            assertTrue(traces.all { it.getBooleanProperty("active") })
            assertTrue("The final leg must remain rendered", traces.maxOf { it.getNumberProperty("endProgress").toDouble() } > .97)
            assertTrue("The first leg must remain rendered", traces.minOf { it.getNumberProperty("progress").toDouble() } < .03)
            // Source queries can return the same feature from several loaded map tiles.
            val spans = traces.map { it.getNumberProperty("progress").toDouble() to it.getNumberProperty("endProgress").toDouble() }.distinct()
            assertEquals("This same-floor itinerary must keep its corners in one joined line: $spans", 1, spans.size)
            assertTrue(traces.any { (it.geometry() as LineString).coordinates().size > 8 })
            assertTrue("The native gradient must actually render", map.queryRenderedFeatures(RectF(0f, 0f, 3000f, 3000f), "guide-lines").isNotEmpty())
        }
        compose.onNodeWithTag("tour-overview").assertDoesNotExist()
        compose.onNodeWithText("补充关注").assertDoesNotExist()
        compose.onNodeWithTag("tour-generate").assertDoesNotExist()
        shot("tour-loop-gradient")
        assertEquals(initial, plan())
    }

    @Test fun undatedDayOneOnlyBoothsAreNotOfferedForDayTwo() {
        prefs.edit().clear().commit()
        val now = Instant.parse("2026-08-01T00:00:00Z")
        val profile = testProfile(Account(Platform.X, "day-one-only", null, "画师", "C108 東N01a", now, now, setOf("test")))
        compose.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(listOf(profile), null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) }
        } }
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("drawer-tour").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-tour").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("tour-include-undated").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("map-options").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("map-day-2") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("map-day-2").performClick()
        compose.onNodeWithTag("map-options").assertTextContains("第 2 天", substring = true)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tour-include-undated").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("tour-generate").assertDoesNotExist()
    }
    @Test fun buildEditSaveAndNavigateAVisitListWithoutChangingLabelsIntoOrder() {
        device.atNode("east7@1F")
        prefs.edit().clear().putString("C108-1", TourPlan("east7@1F").encode()).commit()
        if (InstrumentationRegistry.getArguments().getString("mapOrientation") == "landscape") {
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        }
        val now = Instant.parse("2025-12-01T00:00:00Z")
        val profiles = listOf("東W48a", "東W47a", "東A01a", "東W48b").mapIndexed { i, booth ->
            testProfile(Account(if (i == 3) Platform.PIXIV else Platform.X, "$i", null, "画师 $i", "C108 1日目 $booth", now, now, setOf("test")))
        }
        val restore = StateRestorationTester(compose)
        restore.setContent { CompositionLocalProvider(LocalPlannerPreferences provides prefs) {
            GoozTheme { VenueMapScreen(profiles, null, 1, {}, {}, packageKey = "c108", devicePosition = device::Connect) }
        } }
        compose.waitUntil(25_000) { compose.onAllNodes(hasTestTag("tour-generate") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("drawer-tour").performClick()
        scrollTo("tour-generate")
        compose.onNodeWithTag("tour-generate").performClick()
        compose.waitUntil(20_000) { plan().stops.size == 3 }
        val second = plan().stops[1].tableId
        scrollTo("tour-stop-$second")
        val card = compose.onNodeWithTag("tour-stop-$second").fetchSemanticsNode().boundsInWindow
        val handle = compose.onNodeWithTag("tour-drag-$second").fetchSemanticsNode().boundsInWindow.center
        val listTop = compose.onNodeWithTag("tour-panel").fetchSemanticsNode().boundsInWindow.top
        shot("tour-before-drag")
        dragOnScreen(handle, handle.copy(y = (handle.y - card.height - 96).coerceAtLeast(listTop + 24)), 300) { compose.mainClock.advanceTimeBy(it) }
        shot("tour-after-drag")
        assertEquals("Handle must move the second item to the first position: ${plan().stops}", second, plan().stops.first().tableId)
        val order = plan().stops.map { it.tableId }
        scrollTo("tour-stop-$second")
        compose.onNodeWithTag("tour-priority-$second-MUST").assertDoesNotExist()
        compose.onNodeWithTag("tour-inspect-$second").performClick()
        compose.onNodeWithTag("drawer-search").assertIsSelected()
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals(second)
        compose.onNodeWithTag("booth-priority-$second-MUST").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("drawer-tour").performClick()
        compose.waitUntil(5_000) { plan().stops.first().priority == VisitPriority.MUST }
        assertEquals(order, plan().stops.map { it.tableId })
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-day-2").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tour-setup").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tour-start").assertDoesNotExist()
        compose.onNodeWithTag("map-options").performClick()
        compose.onNodeWithTag("map-day-1").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tour-current-location").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(order, plan().stops.map { it.tableId })
        scrollTo("tour-stop-$second")
        shot("tour-list")
        compose.onNodeWithTag("drawer-toggle").performClick()
        shot("tour-overview")
        assertTourVisible()
        compose.onNodeWithTag("drawer-toggle").performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.waitUntil(25_000) { compose.onAllNodesWithTag("tour-panel").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(order, plan().stops.map { it.tableId })
        assertEquals(VisitPriority.MUST, plan().stops.first().priority)
        scrollTo("tour-start")
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tour-start").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("tour-stop-$second").assertIsDisplayed()
        shot("tour-live-peek")
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) compose.onNodeWithTag("drawer-toggle").performClick()
        compose.onNodeWithTag("tour-navigation-list").assertExists()
        compose.onNodeWithTag("tour-navigation-list").performScrollToNode(hasTestTag("tour-stop-$second"))
        compose.onNodeWithTag("tour-stop-$second").assertIsDisplayed()
        shot("tour-live-itinerary")
        compose.onNodeWithTag("tour-navigation-list").performScrollToIndex(0)
        val venue = device.venue
        val start = venue.draft!!.node(venue.navigator.byId.getValue("east7@1F"))
        val legs = TourPlanner(venue.map, venue.navigator, venue.draft!!).prepare(plan(), 1, TourLocation(start.point, start.level))!!.legs
        device.walk(legs.first(), compose::waitForIdle)
        compose.waitUntil(30_000) { plan().resumeId != null }
        assertEquals(VisitStatus.PENDING, plan().stops.first().status)
        compose.onNodeWithTag("tour-next").assertDoesNotExist()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("navigation-destination").fetchSemanticsNodes().any { node ->
            node.config[androidx.compose.ui.semantics.SemanticsProperties.Text].any { it.text.contains(order[1]) || it.text.contains(order[2]) }
        } }
        assertOriginalTrailRemains()
        val destination = compose.onNodeWithTag("navigation-destination").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text]
        compose.onNodeWithTag("tour-navigation-list").performScrollToNode(hasTestTag("tour-inspect-$second"))
        compose.onNodeWithTag("tour-inspect-$second").performClick()
        compose.onNodeWithTag("selected-table").assertContentDescriptionEquals(second)
        compose.onNodeWithTag("booth-priority-$second-MUST").performScrollTo().assertIsSelected()
        compose.onNode(isDialog()).assertDoesNotExist()
        shot("tour-inspect-booth")
        compose.onNodeWithTag("booth-return-navigation").performScrollTo().performClick()
        compose.onNodeWithTag("tour-navigation-list").performScrollToIndex(0)
        assertEquals(destination, compose.onNodeWithTag("navigation-destination").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text])
        compose.onNodeWithTag("drawer-following").performClick()
        compose.onNodeWithText("打开关注列表").assertIsDisplayed()
        compose.onNodeWithTag("navigation-maneuver").assertExists()
        compose.onNodeWithTag("drawer-search").performClick()
        compose.onNodeWithTag("booth-search-toggle").assertIsDisplayed()
        compose.onNodeWithTag("drawer-tour").performClick()
        assertEquals(destination, compose.onNodeWithTag("navigation-destination").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text])
        compose.onNodeWithTag("tour-navigation-list").performScrollToNode(hasTestTag("tour-priority-label-$second"))
        compose.onNodeWithTag("tour-priority-label-$second").assertTextEquals("必去")
        compose.onNodeWithTag("tour-navigation-list").performScrollToIndex(0)
        shot("navigation-tabs-and-priority")
        val saved = plan()
        restore.emulateSavedInstanceStateRestore()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("navigation-maneuver").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(saved, plan())
        assertOriginalTrailRemains()
        compose.onNodeWithTag("navigation-recenter").performClick()
        assertPositionVisible()
        shot("tour-auto-next-stop")
        native { map ->
            val traces = map.style!!.getSourceAs<GeoJsonSource>("guide-traces")!!.querySourceFeatures(null)
            assertTrue(traces.isNotEmpty())
            assertTrue("The remaining tour must be colored", traces.any { it.getBooleanProperty("active") })
        }
        legs.drop(1).forEach { device.walk(it, compose::waitForIdle) }
        compose.waitUntil(50_000) { compose.onAllNodesWithTag("tour-progress").fetchSemanticsNodes().any { node ->
            node.config[androidx.compose.ui.semantics.SemanticsProperties.Text].any { it.text.contains("本轮路线已走完") }
        } }
        assertEquals(3, plan().pending.size)
        assertEquals(order.last(), plan().resumeId)
        compose.onNodeWithTag("tour-progress").assertTextContains("本轮路线已走完", substring = true)
        assertOriginalTrailRemains(allWalked = true)
        shot("tour-all-passed")
        // Saved-state recreation reopens the drawer at its navigation peek height.
        // Expand it as a user would before reaching a lower item in the full itinerary.
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
            compose.onAllNodes(hasTestTag("drawer-toggle") and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "已收起")).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithTag("drawer-toggle").performClick()
        }
        compose.onNodeWithTag("tour-navigation-list").performScrollToNode(hasTestTag("tour-visited-${order.last()}"))
        compose.onNodeWithTag("tour-visited-${order.last()}").performScrollTo().assertIsDisplayed().performClick().assertIsOn()
        compose.onNodeWithTag("tour-navigation-list").performScrollToIndex(0)
        compose.waitUntil(5_000) { plan().pending.size == 2 }
        compose.onNodeWithTag("navigation-end").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("tour-panel").fetchSemanticsNodes().isNotEmpty() }
        scrollTo("tour-visited-$second")
        compose.onNodeWithTag("tour-visited-$second").performClick()
        compose.waitUntil(10_000) { plan().pending.size == 1 }
        compose.onNodeWithTag("tour-visited-$second").assertIsOn().performClick()
        compose.waitUntil(10_000) { plan().pending.size == 2 }
        compose.onNodeWithTag("tour-visited-$second").assertIsOff()
        assertEquals(order.last(), plan().resumeId)
        assertEquals(VisitPriority.MUST, plan().stops.first().priority)
        scrollTo("tour-start")
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("tour-start") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        shot("tour-unvisited-ready")
    }
}
