package app.gooz.android

import app.gooz.android.data.TourPlan
import app.gooz.android.i18n.UiText
import app.gooz.android.map.*
import app.gooz.android.map.routing.*
import org.junit.Assert.*
import org.junit.Test

class RouteHighlightTest {
    private fun point(x: Int, y: Int) = PlanPoint(139.79 + x / longitudeScale(35.63), 35.63 + y / 111320.0)
    private fun path(vararg coordinates: Pair<Int, Int>): TrackedRoute {
        val points = coordinates.map { point(it.first, it.second) }
        val from = GuideNode("start", null, UiText("start"), "1F", points.first())
        val to = from.copy(id = "end", point = points.last())
        return TrackedRoute(GuideRoute(from, to, listOf(GuideStep(from, to, GuideKind.WALK, UiText(""), points)), 1))
    }
    @Test fun squareKeepsClosingAndOutgoingEdgesVisible() {
        val path = path(0 to 0, 100 to 0, 100 to 100, 0 to 100, 0 to 0, -100 to 0)
        val traces = path.highlight.traces()
        assertEquals(5, traces.size)
        assertTrue(traces.all { it.active })
        assertEquals(point(-100, 0), traces.last().b)
        assertEquals(path.length, traces.sumOf { it.a.distanceTo(it.b) }, .001)
        assertEquals(0.0, traces.first().progress, .001)
        assertEquals(1.0, traces.last().endProgress, .001)
    }
    @Test fun outAndBackKeepsBothDirectionsWithDifferentProgress() {
        val path = path(0 to 0, 100 to 0, 30 to 0, 30 to 80)
        val traces = path.highlight.traces()
        assertEquals(3, traces.size)
        assertEquals(traces[0].b, traces[1].a)
        assertTrue(traces[1].progress > traces[0].progress)
        assertEquals(point(30, 80), traces.last().b)
    }
    @Test fun crossingAndRepeatedLoopsNeverHideLaterGeometry() {
        listOf(path(0 to 0, 100 to 100, 0 to 100, 100 to 0, 150 to 0),
            path(0 to 0, 50 to 0, 50 to 50, 0 to 50, 0 to 0, 50 to 0, 50 to 50, 0 to 50, 0 to 0)).forEach { path ->
            val traces = path.highlight.traces()
            assertEquals(path.length, traces.sumOf { it.a.distanceTo(it.b) }, .001)
            assertEquals(path.segments.size, traces.size)
            assertTrue(traces.zipWithNext().all { it.first.endProgress <= it.second.progress })
        }
    }
    @Test fun walkedDistanceTurnsIntoContextWithoutRemovingTheRemainingLoop() {
        val path = path(0 to 0, 100 to 0, 100 to 100, 0 to 100, 0 to 0)
        val traces = path.highlight.traces(25.0)
        assertEquals(25.0, traces.filterNot { it.active }.sumOf { it.a.distanceTo(it.b) }, .001)
        assertEquals(path.length - 25, traces.filter { it.active }.sumOf { it.a.distanceTo(it.b) }, .001)
        assertEquals(point(25, 0), traces.first { it.active }.a)
        assertTrue(path.highlight.traces(path.length).none { it.active })
    }
    @Test fun gradientKeepsCornersInOnePolylineAndSeparatesWalkedContext() {
        val path = path(0 to 0, 100 to 0, 100 to 100, 0 to 100, 0 to 0)
        val painted = path.highlight.strokes(path.highlight.traces(25.0))
        assertEquals(2, painted.size)
        assertFalse(painted.first().active)
        val active = painted.last()
        assertTrue(active.active)
        assertEquals(listOf(point(25, 0), point(100, 0), point(100, 100), point(0, 100), point(0, 0)), active.points)
        assertEquals(path.length, painted.sumOf { stroke -> stroke.points.zipWithNext().sumOf { it.first.distanceTo(it.second) } }, .001)
        assertEquals(0.0, active.progress, .000001)
        assertEquals(1.0, active.endProgress, .000001)
    }
    @Test fun reversalsAndAcuteCornersStayJoinedWithoutChangingTheWalkingPath() {
        val path = path(0 to 0, 100 to 0, 30 to 0, 40 to 80, 0 to 0)
        val stroke = path.highlight.strokes(path.highlight.traces()).single()
        assertEquals(listOf(point(0, 0), point(100, 0), point(30, 0), point(40, 80), point(0, 0)), stroke.points)
    }
    @Test fun filteredFloorRunsDoNotInventAShortcutOrRestartGradientProgress() {
        val path = path(0 to 0, 100 to 0, 100 to 100, 0 to 100)
        val traces = path.highlight.traces()
        val strokes = path.highlight.strokes(listOf(traces.first(), traces.last()))
        assertEquals(2, strokes.size)
        assertEquals(traces.last().progress, strokes.last().progress, .000001)
        assertEquals(listOf(point(100, 100), point(0, 100)), strokes.last().points)
    }
    @Test fun floorsNeverGetConnectedByAnInventedHorizontalLine() {
        val a = GuideNode("a", null, UiText("a"), "1F", point(0, 0))
        val b = a.copy(id = "b", point = point(100, 0))
        val c = b.copy(id = "c", level = "2F")
        val d = a.copy(id = "d", level = "2F")
        val path = TrackedRoute(GuideRoute(a, d, listOf(GuideStep(a, b, GuideKind.WALK, UiText("")),
            GuideStep(b, c, GuideKind.FLOOR, UiText("")), GuideStep(c, d, GuideKind.WALK, UiText(""))), 1))
        assertEquals(listOf("1F", "2F"), path.highlight.traces().map { it.level })
        val strokes = path.highlight.strokes(path.highlight.traces())
        assertEquals(listOf("1F", "2F"), strokes.map { it.level })
        assertTrue(strokes[1].progress > strokes[0].endProgress)
        val active = path.highlight.traces(106.0).filter { it.active }.single()
        assertEquals(c.point, active.a); assertEquals(d.point, active.b)
        val transferOnly = TrackedRoute(GuideRoute(b, c, listOf(GuideStep(b, c, GuideKind.FLOOR, UiText(""))), 1))
        assertTrue(transferOnly.highlight.traces().isEmpty())
    }
    @Test fun selectedStepIsEmphasizedButOtherStepsRemainVisible() {
        val a = GuideNode("a", null, UiText("a"), "1F", point(0, 0))
        val b = a.copy(id = "b", point = point(100, 0))
        val c = a.copy(id = "c", point = point(100, 100))
        val path = TrackedRoute(GuideRoute(a, c, listOf(GuideStep(a, b, GuideKind.WALK, UiText("")), GuideStep(b, c, GuideKind.WALK, UiText(""))), 1))
        assertEquals(listOf(false, true), path.highlight.traces(step = 1).map { it.active })
    }
    @Test fun c108PlazaHasFullGuidanceBeforeAnyPositionUpdate() {
        val venue = fixtureVenue("c108")
        val navigator = VenueNavigator.parse(fixtureDirectory("c108").resolve("navigation.json").readText(), venue)
        val geometry = RouteGeometry.parse(fixtureDirectory("c108").resolve("routing-draft.json").readText(), venue)
        val route = TourPlanner(venue, navigator, geometry).preview(TourPlan("plaza@1F").add("東イ-14").add("東エ-38").add("東C-17"), 1)!!
        val path = TrackedRoute(route)
        assertTrue(path.segments.first().floorChange)
        val traces = path.highlight.traces()
        assertEquals(path.segments.filterNot { it.floorChange }.sumOf { it.length }, traces.sumOf { it.a.distanceTo(it.b) }, .01)
        assertTrue(traces.all { it.active })
        assertEquals("1F", path.initial().level)
        assertEquals(0.0, path.initial().metres, 0.0)
    }
}
