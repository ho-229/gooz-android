package app.gooz.android

import app.gooz.android.data.TourPlan

import app.gooz.android.map.*
import app.gooz.android.i18n.UiText
import org.junit.Assert.*
import org.junit.Test

class PreparedTourTest {
    private val venue = fixtureVenue("c108")
    private val navigator = VenueNavigator.parse(fixtureDirectory("c108").resolve("navigation.json").readText(), venue)
    private val geometry = DebugRouteGeometry.parse(fixtureDirectory("c108").resolve("routing-draft.json").readText(), venue)

    @Test fun coldContainmentDoesNotInitializeIndoorRoutingGrids() {
        val corridor = navigator.byId.getValue("entrance@2F")
        assertTrue(geometry.containsLocation(navigator, TourLocation(corridor.point, corridor.level)))
        val hall = venue.halls.first { it.id == "east7" }
        assertTrue(geometry.containsLocation(navigator, TourLocation(hall.polygon.first().interpolate(venue.byId.getValue("東W-48").center, .5), "1F")))
        // Inspect the cache to assert no costly grids were constructed, independent of machine speed.
        val field = DebugRouteGeometry::class.java.getDeclaredField("indoor").apply { isAccessible = true }
        assertTrue((field.get(geometry) as Map<*, *>).isEmpty())
    }

    @Test fun preparedLegsExactlyMatchThePreviewAndKeepACumulativeOffset() {
        val plan = TourPlan("east7@1F").add("東W-48").add("東W-47").add("東A-01")
        val prepared = TourPlanner(venue, navigator, geometry).prepare(plan, 1)!!
        assertEquals(plan.stops.map { it.tableId }, prepared.legs.map { it.route.destination.id })
        assertEquals(prepared.legs.sumOf { it.length }, prepared.path.length, .0001)
        assertEquals(prepared.legs.flatMap { it.route.steps }, prepared.path.route.steps)
        assertEquals(0.0, prepared.completedBefore("東W-48"), 0.0)
        assertEquals(prepared.legs.first().length, prepared.completedBefore("東W-47"), .0001)
        assertEquals(1, prepared.index("東W-47"))
        assertEquals(-1, prepared.index("missing"))
        assertNotEquals(prepared.legs.first().initial().point, prepared.legs.last().initial().point)
    }

    @Test fun simulationAdvancesContinuouslyDuringFloorChangeAndNeverRematchesCrossings() {
        val a = GuideNode("a", null, UiText("起点"), "1F", PlanPoint(139.79, 35.63))
        val b = a.copy(id = "b", level = "2F")
        val c = b.copy(id = "c", point = PlanPoint(139.791, 35.63))
        val path = TrackedRoute(GuideRoute(a, c, listOf(GuideStep(a, b, GuideKind.FLOOR, UiText(""), listOf(a.point, b.point)),
            GuideStep(b, c, GuideKind.WALK, UiText(""), listOf(b.point, c.point))), 1))
        val source = MockNavigationPositionSource(path)
        val middle = source.progress(6.0, 1000, 1.35)
        assertEquals(6.0, middle.metres, 0.0)
        assertEquals(a.point, middle.point)
        assertEquals("1F", middle.level)
        assertFalse(middle.arrived)
        assertEquals("2F", source.progress(12.1, 2000, 1.35).level)
        assertTrue(source.progress(path.length, 3000, 1.35).arrived)
        assertEquals(path.length, source.progress(path.length + 100.0, 4000, 1.35).metres, 0.0)
    }
}
