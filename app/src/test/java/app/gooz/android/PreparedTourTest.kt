package app.gooz.android

import app.gooz.android.data.TourPlan
import app.gooz.android.i18n.UiText
import app.gooz.android.map.*
import app.gooz.android.map.routing.*
import org.junit.Assert.*
import org.junit.Test

class PreparedTourTest {
    private val venue = fixtureVenue("c108")
    private val navigator = VenueNavigator.parse(fixtureDirectory("c108").resolve("navigation.json").readText(), venue)
    private val geometry = RouteGeometry.parse(fixtureDirectory("c108").resolve("routing-draft.json").readText(), venue)

    @Test fun eastParkingWalksViaTicketGateAndArrivesAtFirstBooth() {
        val parking = TourLocation(PlanPoint(139.7991, 35.6355), "1F")
        assertFalse(geometry.containsLocation(navigator, parking))
        val entry = venue.admissions.single { it.id == "AM_EAST" }
        val tour = TourPlan().chooseAdmission(entry).add("東W-48").add("東W-47")
        val prepared = TourPlanner(venue, navigator, geometry).prepare(tour, 1, parking)!!
        val path = prepared.legs.first()
        val first = path.route.steps.first()
        assertEquals(parking.point, first.from.point)
        assertEquals(GuideKind.OUTDOOR, first.kind)
        assertEquals(entry.nodeId, first.to.id)
        assertTrue(first.geometry.size > 3)
        var progress = path.initial()
        var time = 0L
        fun fix(point: PlanPoint) {
            progress = path.update(progress, NavigationFix(point, "1F", 0.0, ++time * 1000))
            assertFalse(progress.offRoute)
        }
        repeat(4) { fix(parking.point) }
        assertEquals(Maneuver.JOIN_WALKWAY, path.cue(progress).maneuver)
        for (metre in 0 until path.length.toInt() step 3) fix(path.pointAt(metre.toDouble()))
        repeat(3) { fix(path.route.destination.point) }
        assertTrue(progress.arrived)
        assertEquals("東W-48", prepared.legs.last().route.origin.id)
    }

    @Test fun westTicketFromEastParkingUsesGroundWalkAndPlazaFloorChange() {
        val location = TourLocation(PlanPoint(139.7991, 35.6355), "1F")
        val route = geometry.fromLocation(navigator, location, "東W-48", 1, "admission-west@2F")
        assertEquals("plaza@1F", route.steps.first().to.id)
        assertTrue(route.steps.any { it.kind == GuideKind.FLOOR && it.to.id == "plaza@2F" })
        assertTrue(route.steps.any { it.to.id == "admission-west@2F" })
        assertFalse(route.steps.any { it.to.id == "admission-east@1F" })
    }

    @Test fun mapBoundaryControlsStartEvenFarFromTheWalkingNetwork() {
        val (west, south, east) = venue.bounds
        for (point in listOf(PlanPoint(west, south), PlanPoint(east, south))) {
            for (floor in listOf("1F", "2F", "4F")) {
                val start = TourLocation(point, floor)
                val route = geometry.fromLocation(navigator, start, "東W-48", 1, "admission-west@2F")
                val path = TrackedRoute(route)
                val initial = path.initial()
                assertEquals(point, initial.point)
                assertEquals(floor, initial.level)
                assertEquals(Maneuver.JOIN_WALKWAY, path.cue(initial).maneuver)
                assertTrue(path.cue(initial).distance > 150)
                assertTrue(route.steps.any { it.to.id == "admission-west@2F" })
            }
        }
        val outside = TourLocation(PlanPoint(east + .00001, south), "1F")
        assertThrows(app.gooz.android.i18n.UiException::class.java) {
            geometry.fromLocation(navigator, outside, "東W-48", 1)
        }
    }

    @Test fun indoorOnlyMapJoinsAtItsAdmissionDoor() {
        val map = fixtureVenue("ink-fair")
        val dir = fixtureDirectory("ink-fair")
        val nav = VenueNavigator.parse(dir.resolve("navigation.json").readText(), map)
        val geometry = RouteGeometry.parse(dir.resolve("routing-draft.json").readText(), map)
        val start = TourLocation(PlanPoint(map.bounds[2], map.bounds[3]), "ground")
        val route = geometry.fromLocation(nav, start, "north-desk", 1)
        val first = route.steps.first()
        assertEquals("main-door", first.to.id)
        assertEquals(listOf(first.to.point), first.geometry)
        assertTrue(TrackedRoute(route).initial().seekingWalkway)
    }

    @Test fun stationPlatformCannotCrossHallsBeforeTheEastCheckpoint() {
        val station = navigator.byId.getValue("station-bigsight@platform")
        val gate = "admission-east@1F"
        val route = geometry.fromLocation(navigator, TourLocation(station.point, station.level), "東W-48", 1, gate)
        val entry = route.steps.indexOfFirst { it.to.id == gate }
        assertTrue(entry > 0)
        assertTrue(route.steps.take(entry).all { it.to.id in navigator.publicNodes })
        assertTrue(route.steps.take(entry).any { it.kind == GuideKind.FLOOR && it.to.id == "plaza@1F" })
        assertTrue(route.steps.drop(entry + 1).any { it.from.id == gate && it.to.id == "east7@1F" })
    }

    @Test fun coldContainmentDoesNotInitializeIndoorRoutingGrids() {
        val corridor = navigator.byId.getValue("entrance@2F")
        assertTrue(geometry.containsLocation(navigator, TourLocation(corridor.point, corridor.level)))
        val hall = venue.halls.first { it.id == "east7" }
        assertTrue(geometry.containsLocation(navigator, TourLocation(hall.polygon.first().interpolate(venue.byId.getValue("東W-48").center, .5), "1F")))
        // Inspect the cache to assert no costly grids were constructed, independent of machine speed.
        val field = RouteGeometry::class.java.getDeclaredField("indoor").apply { isAccessible = true }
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
