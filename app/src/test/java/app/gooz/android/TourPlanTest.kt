package app.gooz.android

import app.gooz.android.data.*
import app.gooz.android.map.booths.MapMatching
import app.gooz.android.map.routing.*
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class TourPlanTest {
    private val venue = fixtureVenue("c107")
    private val navigator = VenueNavigator.parse(fixtureDirectory("c107").resolve("navigation.json").readText(), venue)
    private val geometry = RouteGeometry.parse(fixtureDirectory("c107").resolve("routing-draft.json").readText(), venue)
    private val planner = TourPlanner(venue, navigator, geometry)

    @Test fun labelsNeverReorderAndManualOrderSurvivesSaving() {
        val plan = TourPlan().add("東A-01").add("東W-56").add("東B-01").add("東A-01")
            .priority("東B-01", VisitPriority.MUST).move("東W-56", -1)
        assertEquals(listOf("東W-56", "東A-01", "東B-01"), plan.stops.map { it.tableId })
        assertEquals(plan, TourPlan.decode(plan.encode()))
        assertEquals(2, plan.remove("東W-56").stops.size)
    }
    @Test fun closestRouteStartsAtEntryAndIgnoresPersonalLabels() {
        val plan = TourPlan("east8@1F").add("東A-01").add("東W-56").add("東Z-56")
        val result = planner.order(plan, 1)
        val closest = plan.stops.minBy { TrackedRoute(planner.leg(plan.entryId, it.tableId, 1)).length }
        assertEquals(closest.tableId, result.stops.first().tableId)
        assertEquals(result.stops.map { it.tableId }, planner.order(plan.priority("東A-01", VisitPriority.MUST), 1).stops.map { it.tableId })
        assertEquals(plan.stops.toSet(), result.stops.toSet())
    }
    @Test fun consecutiveBoothsConnectWithoutReturningToEntranceAndCrossHallPathsJoin() {
        val first = planner.leg("east8@1F", "東W-56", 1)
        val next = planner.leg("東W-56", "東W-55", 1)
        assertEquals(first.destination.point, next.origin.point)
        assertTrue(TrackedRoute(next).length < 12)
        val cross = planner.leg("東W-55", "東A-01", 1)
        assertEquals(next.destination.point, cross.origin.point)
        cross.steps.zipWithNext().forEach { (a, b) -> assertEquals(a.geometry.last(), b.geometry.first()) }
    }
    @Test fun arrivalChangesPositionButNotVisitStatusAndLabelsNeverMovePosition() {
        val plan = TourPlan().add("東W-56").add("東W-55").add("東A-01")
            .arrive("東W-56").status("東A-01", VisitStatus.VISITED)
        assertEquals("東W-56", plan.resumeId)
        assertEquals(listOf("東W-56", "東W-55"), plan.pending.map { it.tableId })
        assertEquals("東W-56", planner.preview(TourPlan.decode(plan.encode()), 1)!!.origin.id)
        assertEquals(plan.resumeId, plan.status("東A-01", VisitStatus.PENDING).resumeId)
        assertEquals(VisitStatus.PENDING, plan.stops.first().status)
    }

    @Test fun allBoothsRemainUnvisitedUntilCheckedAndCanBeUnchecked() {
        val initial = TourPlan("east8@1F").add("東W-56").add("東W-55").add("東A-01")
        var plan = initial
        initial.stops.forEach { stop ->
            plan = TourPlan.decode(plan.arrive(stop.tableId).encode())
        }
        assertEquals(initial.stops, plan.pending)
        assertEquals(plan, plan.arrive("東A-01"))
        val checked = plan.status("東W-56", VisitStatus.VISITED)
        assertEquals(listOf("東W-55", "東A-01"), checked.pending.map { it.tableId })
        assertEquals("東A-01", checked.resumeId)
        assertEquals(plan, checked.status("東W-56", VisitStatus.PENDING))
    }

    @Test fun oldPlansKeepVisitsOrderAndLabelsAndDiscardRevisitAndSkipStates() {
        val old = """{"entry":"east8@1F","resume":"東W-56","stops":[{"id":"東W-56","priority":"MUST","status":"VISITED"},{"id":"東W-55","priority":"NORMAL","status":"PENDING","passed":true},{"id":"東A-01","priority":"OPTIONAL","status":"SKIPPED"}]}"""
        val plan = TourPlan.decode(old)
        assertEquals("東W-56", plan.resumeId)
        assertEquals(VisitStatus.VISITED, plan.stops.first().status)
        assertEquals(listOf("東W-55", "東A-01"), plan.pending.map { it.tableId })
        assertEquals(VisitPriority.OPTIONAL, plan.stops.last().priority)
        assertFalse(plan.encode().contains("passed"))
        assertFalse(plan.encode().contains("SKIPPED"))
        assertEquals(plan, TourPlan.decode(plan.encode()))
        assertNull(TourPlan.decode(TourPlan().encode()).resumeId)
    }
    @Test fun duplicateAccountsShareOneStopAndUndatedCluesNeedOptIn() {
        val now = Instant.parse("2025-12-01T00:00:00Z")
        val profiles = listOf(Platform.X to "C107 1日目 東A01a", Platform.PIXIV to "C107 1日目 東A01b", Platform.X to "C107 東W56a")
            .mapIndexed { index, (platform, bio) -> testProfile(Account(platform, "$index", null, "画师$index", bio, now, now, setOf("test"))) }
        val clues = MapMatching.clues(profiles, venue)
        assertEquals(listOf("東A-01"), tourCandidates(clues, 1))
        assertEquals(listOf("東A-01", "東W-56"), tourCandidates(clues, 1, true))
        assertTrue(tourCandidates(clues, 2).isEmpty())
    }
}
