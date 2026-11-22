package app.gooz.android

import app.gooz.android.map.*
import app.gooz.android.map.routing.*
import org.junit.Assert.*
import org.junit.Test

class C109RoutingTest {
    companion object {
        private fun asset(name: String) = fixtureDirectory("c109").resolve("$name.json").readText()
        private val venue = fixtureVenue("c109")
        private val navigator = VenueNavigator.parse(asset("navigation"), venue)
        private val draft = RouteGeometry.parse(asset("routing-draft"), venue)
    }
    @Test fun everyC109TableFitsItsHallAndHasAReachableApproach() {
        val failures = mutableListOf<String>()
        venue.tables.forEach { table -> runCatching {
            val hall = venue.halls.single { it.id == table.routingArea }
            table.polygon.forEach { assertTrue("outside hall", inside(it, hall.polygon)) }
            val route = draft.between(navigator, "${table.routingArea}@1F", table.id, 1)
            assertTrue("No approach", route.steps.single().geometry.isNotEmpty())
            assertTrue("Far from table", route.destination.point.distanceTo(table.center) < 4)
        }.onFailure { failures += "${table.id}: ${it.message}" } }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
    @Test fun routesAcrossEightHallsAreContinuousAndAvoidTables() {
        listOf("東イ-01", "東セ-24", "東ユ-52", "東A-18", "東W-48", "西め-73", "西あ-01", "南t-01", "南b-46").forEach { id ->
            val table = venue.byId.getValue(id)
            val route = draft.between(navigator, "station-bigsight@platform", id, 1)
            route.steps.zipWithNext().forEach { (a,b) -> assertEquals("$id disconnected", a.geometry.last(), b.geometry.first()) }
            val hall = venue.halls.single { it.id == table.routingArea }.polygon
            val obstacles = venue.tables.filter { it.routingArea == table.routingArea }
            route.steps.last().geometry.zipWithNext().forEach { (a,b) ->
                val count = (a.distanceTo(b)/.25).toInt().coerceAtLeast(1)
                for (i in 0..count) {
                    val p = a.interpolate(b, i.toDouble()/count)
                    assertTrue("$id leaves hall", inside(p,hall))
                    assertFalse("$id crosses table", obstacles.any { inside(p,it.polygon) })
                }
            }
        }
    }
    private fun inside(p: PlanPoint, polygon: List<PlanPoint>): Boolean {
        var result = false
        polygon.indices.forEach { i ->
            val a=polygon[i]; val b=polygon[(i+1)%polygon.size]
            if ((a.y>p.y)!=(b.y>p.y) && p.x<(b.x-a.x)*(p.y-a.y)/(b.y-a.y)+a.x) result=!result
        }
        return result
    }
}
