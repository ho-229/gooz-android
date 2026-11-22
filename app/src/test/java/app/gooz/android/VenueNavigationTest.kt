package app.gooz.android

import app.gooz.android.i18n.UiText
import app.gooz.android.map.routing.*
import org.junit.Assert.*
import org.junit.Test

class VenueNavigationTest {
    private val venue = fixtureVenue("c107")
    private val navigator = VenueNavigator.parse(fixtureDirectory("c107").resolve("navigation.json").readText(), venue)
    private fun session(origin: String, destination: String, node: String? = null, day: Int = 1) =
        GuideSession().begin(destination, day, node ?: navigator.targets(venue, destination).singleOrNull()?.id).chooseOrigin(origin)
    private fun route(session: GuideSession) = navigator.plan(venue, session).also { assertNull(it.error) }.route!!

    @Test fun stationToBoothCrossesBridgeThenChangesFloorBeforeFindingTable() {
        val route = route(session("station-bigsight@platform", "東A-01"))
        assertEquals("station-bigsight@platform", route.origin.id)
        assertEquals("東A-01", route.destination.id)
        assertTrue(route.steps.any { it.to.id == "bridge@2F" })
        val change = route.steps.single { it.kind == GuideKind.FLOOR }
        assertEquals("galleria@2F", change.from.id)
        assertEquals("galleria@1F", change.to.id)
        assertEquals(GuideKind.BOOTH, route.steps.last().kind)
        assertEquals("east7@1F", route.steps.last().from.id)
        assertEquals("東A-01", route.steps.last().instruction.args.single())
        assertTrue(route.steps.last().geometry.isEmpty())
    }

    @Test fun westAndSouthRequireFloorChoiceAndRouteIncludesBothChanges() {
        val incomplete = session("west@4F", "south")
        assertNull(navigator.plan(venue, incomplete).route)
        assertEquals(R.string.text_choose_the_destination_floor, navigator.plan(venue, incomplete).error!!.id)
        val route = route(incomplete.copy(destinationNodeId = "south@4F"))
        assertEquals(listOf("2F", "4F"), route.steps.filter { it.kind == GuideKind.FLOOR }.map { it.to.level })
        assertEquals("south@4F", route.destination.id)
        assertTrue(route.steps.any { it.to.id == "event-plaza@2F" })
    }

    @Test fun reverseJourneyReversesInstructionsAndGeometry() {
        val forward = route(session("north-concourse@2F", "bridge"))
        val reverse = route(session("bridge@2F", "north-concourse"))
        assertEquals(1, forward.steps.size)
        assertEquals(1, reverse.steps.size)
        assertEquals(forward.steps.single().geometry.reversed(), reverse.steps.single().geometry)
        assertEquals(reverse.steps.single().to.name, reverse.steps.single().instruction.args[0])
        assertNotEquals(forward.steps.single().instruction, reverse.steps.single().instruction)
    }

    @Test fun dayClosureAndClosedOriginsCannotBecomeRoutes() {
        assertNull(navigator.plan(venue, session("east7@1F", "東N-01", day = 2)).route)
        assertNotNull(navigator.plan(venue, session("east7@1F", "東N-01", day = 1)).route)
        assertEquals(R.string.text_this_hall_is_closed_during, navigator.plan(venue, session("east7@1F", "east1")).error!!.id)
        val closed = venue.copy(halls = venue.halls.map { if (it.id == "east7") it.copy(closed = true) else it })
        assertNull(navigator.plan(closed, session("east7@1F", "east8")).route)
        assertNull(navigator.plan(closed, session("east8@1F", "東A-01")).route)
    }

    @Test fun unmappedLegsHaveNoSyntheticLinesAndFloorEdgesAreExplicit() {
        assertEquals(23, navigator.nodes.size)
        assertEquals(24, navigator.edges.size)
        assertTrue(navigator.edges.filter { it.geometry.isNotEmpty() }.all { it.kind == GuideKind.CONNECTION })
        navigator.edges.forEach { edge ->
            val from = navigator.byId.getValue(edge.from); val to = navigator.byId.getValue(edge.to)
            if (from.level in setOf("1F", "2F", "4F") && to.level in setOf("1F", "2F", "4F") && from.level != to.level) {
                assertEquals(GuideKind.FLOOR, edge.kind)
                assertTrue(edge.geometry.isEmpty())
            }
            if (edge.geometry.isNotEmpty()) {
                assertEquals(from.point, edge.geometry.first()); assertEquals(to.point, edge.geometry.last())
                assertTrue(edge.geometry.all(venue::contains))
            }
        }
    }

    @Test fun unavailableConnectionDoesNotFallBackToStraightLine() {
        val disconnected = VenueNavigator(navigator.nodes, navigator.edges.filter { it.from != "link@1F" && it.to != "link@1F" })
        val plan = disconnected.plan(venue, session("station-bigsight@platform", "東A-01"))
        assertNull(plan.route)
        assertEquals(R.string.text_no_route_is_available_between_these_locations_follow_on_site_sign, plan.error!!.id)
    }

    @Test fun allPublishedOriginsCanReachEveryPublishedDestination() {
        navigator.nodes.forEach { origin -> navigator.nodes.filter { it.destination && it.placeId != null }.forEach { target ->
            val route = route(session(origin.id, target.placeId!!, target.id))
            assertEquals(origin.id, route.origin.id); assertEquals(target.id, route.destination.id)
            assertEquals(route.steps.map { it.to.id }.size, route.steps.map { it.to.id }.distinct().size)
        } }
    }

    @Test fun samePlaceHasNoFakeStepButSameHallBoothHasAnIndoorLeg() {
        val same = session("east7@1F", "east7")
        val plan = navigator.plan(venue, same)
        assertTrue(plan.route!!.steps.isEmpty())
        assertEquals(GuideStage.GUIDING, same.preview(plan).start(plan).stage)
        val booth = route(session("east7@1F", "東A-01"))
        assertEquals(listOf(GuideKind.BOOTH), booth.steps.map { it.kind })
    }

    @Test fun sameBuildingFloorChangeDoesNotRequireAnUnnecessaryConcourseStop() {
        listOf("west", "south").forEach { hall ->
            val route = route(session("$hall@1F", hall, "$hall@4F"))
            assertEquals(1, route.steps.size)
            assertEquals(GuideKind.FLOOR, route.steps.single().kind)
            assertEquals("4F", route.steps.single().to.level)
        }
    }

    @Test fun navigationRequiresPreviewAndAValidPlan() {
        val initial = session("east7@1F", "east8")
        val plan = navigator.plan(venue, initial)
        assertEquals(initial, initial.start(plan))
        assertEquals(initial, initial.preview(GuidePlan(error = UiText("unavailable"))))
        val preview = initial.preview(plan)
        assertEquals(GuideStage.PREVIEW, preview.stage)
        assertEquals(preview, preview.start(GuidePlan(error = UiText("unavailable"))))
        assertEquals(GuideStage.GUIDING, preview.start(plan).stage)
    }

    @Test fun savedNavigationKeepsRouteSelectionAndDay() {
        val initial = session("west@4F", "south", "south@1F", 2)
        val plan = navigator.plan(venue, initial)
        val active = initial.preview(plan).start(plan)
        assertEquals(active, GuideSession.decode(active.encode()))
        assertEquals("west@4F", active.originId)
        assertEquals("south@1F", active.destinationNodeId)
        assertEquals(2, active.day)
        assertEquals(GuideSession(), GuideSession.decode("invalid"))
        assertEquals(GuideSession(), GuideSession.decode(active.encode().replace("\"day\":2", "\"day\":8")))
    }
}
