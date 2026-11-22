package app.gooz.android

import app.gooz.android.data.TourHistory
import app.gooz.android.data.TourPlan
import app.gooz.android.data.VisitPriority
import app.gooz.android.data.VisitStatus
import app.gooz.android.map.routing.*
import org.junit.Assert.*
import org.junit.Test

class TourEditingTest {
    @Test fun undoRedoRestoresListEditsWithoutRewindingLocationAndNewEditsClearRedo() {
        val original = TourPlan("east7@1F").add("東W-48").add("東W-47")
        val edited = original.move("東W-47", -1).priority("東W-47", VisitPriority.MUST).status("東W-48", VisitStatus.VISITED)
        val history = TourHistory().record(original.stops, edited.stops)
        val (undone, afterUndo) = history.undo(edited.arrive("東W-48"))
        assertEquals(original.stops, undone.stops)
        assertEquals("東W-48", undone.resumeId)
        val (redone, afterRedo) = TourHistory.decode(afterUndo.encode()).redo(undone)
        assertEquals(edited.stops, redone.stops)
        assertEquals("東W-48", redone.resumeId)
        assertFalse(afterRedo.canRedo)
        assertFalse(afterUndo.record(undone.stops, undone.remove("東W-48").stops).canRedo)
        assertEquals(afterUndo, afterUndo.record(undone.stops, undone.stops))
    }
    private val venue by lazy { fixtureVenue("c108") }
    private val navigator by lazy { VenueNavigator.parse(fixtureDirectory("c108").resolve("navigation.json").readText(), venue) }
    private val geometry by lazy { RouteGeometry.parse(fixtureDirectory("c108").resolve("routing-draft.json").readText(), venue) }

    @Test fun indoorPositionStartsInAisleInsteadOfReturningToEntryAndCrossHallPathJoins() {
        val at = geometry.between(navigator, "east7@1F", "東W-48", 1).destination.point
        val location = TourLocation(at, "1F")
        assertTrue(geometry.containsLocation(navigator, location))
        val nearby = geometry.fromLocation(navigator, location, "東W-47", 1)
        assertTrue(at.distanceTo(nearby.origin.point) < 1)
        assertTrue(TrackedRoute(nearby).length < 15)
        val cross = geometry.fromLocation(navigator, location, "西あ-01", 1)
        cross.steps.zipWithNext().forEach { (a, b) -> assertTrue(a.geometry.last().distanceTo(b.geometry.first()) < .1) }
        assertEquals("1F", cross.origin.level)
        val plan = TourPlan("entrance@2F").add("東A-01").add("東W-47")
        val ordered = TourPlanner(venue, navigator, geometry).order(plan, 1, location)
        assertEquals("東W-47", ordered.stops.first().tableId)
    }
    @Test fun stationsAreOutsideAndCorridorPositionPreservesFloorAndStartsAtProjection() {
        val station = navigator.byId.getValue("station-bigsight@platform")
        assertFalse(geometry.containsLocation(navigator, TourLocation(station.point, "2F")))
        val route = geometry.between(navigator, "entrance@2F", "東W-48", 1)
        val step = route.steps.first { it.kind == GuideKind.CONNECTION && it.geometry.zipWithNext().any { (a,b) -> a.distanceTo(b) > 15 } }
        val pair = step.geometry.zipWithNext().first { (a,b) -> a.distanceTo(b) > 15 }
        val p = pair.first.interpolate(pair.second, .5)
        val location = TourLocation(p, "2F")
        assertTrue(geometry.containsLocation(navigator, location))
        val next = geometry.fromLocation(navigator, location, "東W-48", 1)
        assertEquals("2F", next.origin.level)
        assertTrue(p.distanceTo(next.origin.point) < 1)
        next.steps.zipWithNext().forEach { (a,b) -> assertTrue(a.geometry.last().distanceTo(b.geometry.first()) < .1) }
        assertEquals(location, TourLocation.decode(location.encode()))
    }
}
