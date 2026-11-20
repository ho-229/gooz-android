package app.gooz.android

import app.gooz.android.data.VisitPriority
import app.gooz.android.data.TourPlan

import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.ClueContext
import app.gooz.android.analysis.ProfileParser
import app.gooz.android.map.*
import org.junit.Assert.*
import org.junit.Test

class C108MapTest {
    companion object {
        private val venue = fixtureVenue("c108")
        private val navigator = VenueNavigator.parse(fixtureDirectory("c108").resolve("navigation.json").readText(), venue)
        private val draft = DebugRouteGeometry.parse(fixtureDirectory("c108").resolve("routing-draft.json").readText(), venue)
    }
    @Test fun allEightCircleHallsFollowThePublishedAllocationAndGaps() {
        assertEquals("C108", venue.event)
        assertEquals("8/15 第一天", venue.dayLabel(1))
        assertEquals("8/16 第二天", venue.dayLabel(2))
        assertEquals(mapOf("east1" to 789, "east2" to 823, "east3" to 785, "east7" to 1014,
            "west1" to 753, "west2" to 747, "south1" to 470, "south2" to 430), venue.tables.groupingBy { it.routingArea }.eachCount())
        assertEquals(setOf("east4", "east5", "east6"), venue.halls.filter { it.closed }.map { it.id }.toSet())
        assertEquals(5811, venue.byId.size)
        assertEquals(5697, venue.tables.count { 2 in it.days })
        assertTrue(venue.tables.filter { it.days == setOf(1) }.all { it.labelGroup in setOf("イ", "N", "O", "P") })
        listOf("東ア-89", "東ア-92", "西め-62", "西あ-65", "西あ-16", "西あ-21", "東X-01").forEach { assertNull(it, venue.byId[it]) }
        mapOf("東ア-39" to "east1", "東ア-40" to "east2", "東ア-57" to "east3", "東ア-95" to "east3",
            "東W-48" to "east7", "西め-16" to "west1", "西あ-73" to "west2", "南a-32" to "south2", "南a-33" to "south1")
            .forEach { (id, hall) -> assertEquals(id, hall, venue.byId.getValue(id).routingArea) }
        venue.tables.forEach { table ->
            val hall = venue.halls.single { it.id == table.routingArea }
            table.polygon.forEach { assertTrue("${table.id} outside ${hall.id}", inside(it, hall.polygon)) }
            if (hall.id.startsWith("west") || hall.id.startsWith("south")) {
                val parent = venue.halls.single { it.id == hall.id.dropLast(1) }
                table.polygon.forEach { assertTrue("${table.id} outside physical building", inside(it, parent.polygon)) }
            }
        }
    }
    @Test fun matchingNeverMovesOldEditionCluesOntoNewTables() {
        val bios = listOf("C107 1日目 東A01a", "C108 土曜日 東ア01a", "C108 日曜日 西あ01a", "C108 8/15 南a01b",
            "C108 8月16日 南a33a", "C108 2日目 東イ01a", "C108 日曜日 東N01a", "C108 参加予定 東A01a",
            "C108 不参加 東A01a", "C108 1日目 日曜日 東A01a")
        val clues = MapMatching.clues(bios.mapIndexed { i, bio -> testProfile(account(id = "$i", bio = bio), venue.testCalendar()) }, venue)
        assertEquals(listOf("東ア-01", "西あ-01", "南a-01", "南a-33"), clues.map { it.tableId })
        assertEquals(listOf(1, 2, 1, 2), clues.map { it.day })
        val mixed = testProfile(account(bio = "C107 1日目 東W56a / C108 日曜日 西あ01a"))
        assertEquals(listOf("西あ-01"), MapMatching.clues(listOf(mixed), venue).map { it.tableId })
        assertEquals(ClueContext.UNCERTAIN, parseProfile("C108 1日目 日曜日 東A01a", "", calendars = venue.testCalendar()).single().context)
        assertTrue(MapMatching.clues(listOf(testProfile(account(bio = "C107 1日目 東A01a").copy(displayName = "画师"))), venue).isEmpty())
    }
    @Test fun everyTableHasAnApproachFromItsOwnHallEntrance() {
        val failures = mutableListOf<String>()
        venue.tables.forEach { table ->
            runCatching {
                val route = draft.between(navigator, "${table.routingArea}@1F", table.id, 1)
                assertTrue("No approach to ${table.id}", route.steps.single().geometry.isNotEmpty())
                assertTrue("Far from ${table.id}", route.destination.point.distanceTo(table.center) < 4)
            }.onFailure { failures += "${table.id}: ${it.message}" }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
    @Test fun eachHallHasAContinuousRouteFromStationAndNoIndoorTableCrossings() {
        listOf("東イ-01", "東セ-24", "東ヨ-54", "東A-18", "東W-48", "西め-73", "西あ-01", "南t-01", "南b-46").forEach { id ->
            val table = venue.byId.getValue(id)
            val route = draft.between(navigator, "station-bigsight@platform", id, 1)
            route.steps.zipWithNext().forEach { (a, b) -> assertEquals("$id disconnected route", a.geometry.last(), b.geometry.first()) }
            val leg = route.steps.last()
            assertTrue("Grid stair steps for $id: ${leg.geometry.size}", leg.geometry.size < 24)
            val hall = venue.halls.single { it.id == table.routingArea }.polygon
            val obstacles = venue.tables.filter { it.routingArea == table.routingArea }
            leg.geometry.zipWithNext().forEach { (a, b) ->
                val count = (a.distanceTo(b) / .25).toInt().coerceAtLeast(1)
                for (i in 0..count) {
                    val p = a.interpolate(b, i.toDouble() / count)
                    assertTrue("$id leaves hall", inside(p, hall))
                    assertFalse("$id crosses table", obstacles.any { inside(p, it.polygon) })
                }
            }
        }
    }
    @Test fun tourCanCrossEastWestSouthWithoutClosedHallsOrChangingPriorityOrder() {
        val planner = TourPlanner(venue, navigator, draft)
        val plan = TourPlan("station-bigsight@platform").add("東ア-01").add("西あ-01").add("南a-01").add("東A-01")
        val ordered = planner.order(plan, 1)
        assertEquals(plan.stops.toSet(), ordered.stops.toSet())
        assertEquals(ordered.stops.map { it.tableId }, planner.order(plan.priority("東A-01", VisitPriority.MUST), 1).stops.map { it.tableId })
        (listOf(ordered.entryId) + ordered.stops.map { it.tableId }).zipWithNext().forEach { (from, to) ->
            val leg = planner.leg(from, to, 1)
            leg.steps.zipWithNext().forEach { (a, b) -> assertEquals(a.geometry.last(), b.geometry.first()) }
            assertTrue(leg.steps.none { it.to.placeId in setOf("east4", "east5", "east6") })
        }
        val closed = navigator.plan(venue, GuideSession().begin("東O-01", 2, "east7@1F").chooseOrigin("west@1F"))
        assertNull(closed.route)
        assertNotNull(closed.error)
    }
    private fun inside(p: PlanPoint, polygon: List<PlanPoint>): Boolean {
        var result = false
        polygon.indices.forEach { i ->
            val a = polygon[i]; val b = polygon[(i + 1) % polygon.size]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) result = !result
        }
        return result
    }
}
