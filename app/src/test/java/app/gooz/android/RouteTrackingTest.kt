package app.gooz.android

import app.gooz.android.i18n.UiText
import app.gooz.android.map.*
import app.gooz.android.map.position.arTarget
import app.gooz.android.map.routing.*
import app.gooz.android.map.tour.NavigationState
import org.junit.Assert.*
import org.junit.Test

class RouteTrackingTest {
    private val venue = fixtureVenue("c107")
    private val navigator = VenueNavigator.parse(fixtureDirectory("c107").resolve("navigation.json").readText(), venue)
    private val draft = RouteGeometry.parse(fixtureDirectory("c107").resolve("routing-draft.json").readText(), venue)
    private fun route(origin: String, destination: String, node: String? = null): TrackedRoute {
        val session = GuideSession().begin(destination, 1, node ?: navigator.targets(venue, destination).singleOrNull()?.id).chooseOrigin(origin)
        return TrackedRoute(draft.complete(navigator.plan(venue, session).route!!))
    }

    @Test fun arArrowFollowsTheRouteAndStopsAtFloorChanges() {
        val path = route("south@4F", "東Z-56")
        val segment = path.segments.first { !it.floorChange && it.length > 7 }
        val progress = RouteProgress(metres = segment.start, level = segment.level, lastTime = 1000)
        val target = requireNotNull(path.arTarget(progress))
        assertTrue(target.point.distanceTo(path.pointAt(segment.start + 6)) < .01)
        val transfer = path.segments.first { it.floorChange }
        assertNull(path.arTarget(progress.copy(metres = transfer.start, level = transfer.level)))
        assertNull(path.arTarget(progress.copy(offRouteSamples = 3)))
    }

    @Test fun realDataRoutesAdvanceAndArriveWithoutManualStepEvents() {
        listOf(route("station-bigsight@platform", "東A-01"), route("south@4F", "東Z-56"),
            route("west@1F", "west", "west@4F"), route("east7@1F", "station-kokusai")).forEach { path ->
            val source = MockNavigationPositionSource(path)
            var progress = path.initial()
            var distance = 0.0; var tick = 1L
            while (distance < path.length + 8) {
                val next = path.update(progress, source.sample(distance, tick * 100, 27.0))
                assertTrue(next.metres >= progress.metres)
                assertFalse("${path.route.destination.id} at $distance / ${path.length} ${next.level}", next.offRoute)
                progress = next; distance += 2.7; tick++
            }
            repeat(4) { progress = path.update(progress, source.sample(path.length, (tick++) * 100, 27.0)) }
            assertTrue("Did not arrive at ${path.route.destination.id}: $progress / ${path.length}", progress.arrived)
            assertTrue(path.remaining(progress) <= 2.5)
        }
    }

    @Test fun badOrOldFixesDoNotSkipRouteAndWrongFloorDoesNotArrive() {
        val path = route("west@1F", "west", "west@4F")
        val source = MockNavigationPositionSource(path)
        val start = path.update(path.initial(), source.sample(0.0, 1000, 1.35))
        assertEquals(start, path.update(start, source.sample(path.length, 999, 1.35)))
        assertEquals(start, path.update(start, source.sample(path.length, 2000, 1.35).copy(accuracyMetres = 100.0)))
        var wrongFloor = start
        repeat(5) { wrongFloor = path.update(wrongFloor, source.sample(path.length, 2000L + it * 1000, 1.35).copy(level = "1F")) }
        assertFalse(wrongFloor.arrived)
        assertTrue(path.remaining(wrongFloor) > 2.5)
    }

    @Test fun offRouteNeedsRepeatedFixesAndRecoversWithoutAdvancing() {
        val path = route("east7@1F", "東A-01")
        val source = MockNavigationPositionSource(path)
        val fix = source.sample(0.0, 1000, 1.35)
        var state = path.update(path.initial(), fix)
        val distance = state.metres
        repeat(3) { i ->
            state = path.update(state, fix.copy(point = PlanPoint(fix.point.x + .001, fix.point.y + .001), timeMillis = 2000L + i * 1000))
            assertEquals(i == 2, state.offRoute)
        }
        assertEquals(distance, state.metres, .001)
        state = path.update(state, fix.copy(timeMillis = 6000))
        assertFalse(state.offRoute)
    }

    @Test fun upcomingTurnUsesGeometryAndRemainingRouteShrinks() {
        val a = GuideNode("a", null, UiText("起点"), "1F", PlanPoint(139.79, 35.63))
        val corner = PlanPoint(139.79, 35.631)
        val b = GuideNode("b", null, UiText("终点"), "1F", PlanPoint(139.791, 35.631))
        val path = TrackedRoute(GuideRoute(a, b, listOf(GuideStep(a, b, GuideKind.WALK, UiText(""), listOf(a.point, corner, b.point))), 1))
        assertEquals(R.string.text_turn_right, path.cue(path.initial()).instruction.id)
        assertEquals(111.32, path.cue(path.initial()).distance, .05)
        assertTrue(path.lines(80.0, path.length).first().first().distanceTo(a.point) > 75)
        assertEquals(path.length - 80, path.remaining(RouteProgress(metres = 80.0)), .01)
    }

    @Test fun sparseFixAcrossCornerSnapsAndKeepsWholeWalkedTurn() {
        val a = GuideNode("a", null, UiText("a"), "1F", PlanPoint(139.79, 35.63))
        val corner = PlanPoint(a.point.x, a.point.y + .0004)
        val b = a.copy(id = "b", point = PlanPoint(a.point.x + .001, corner.y))
        val path = TrackedRoute(GuideRoute(a, b, listOf(GuideStep(a, b, GuideKind.WALK, UiText(""), listOf(a.point, corner, b.point))), 1))
        val start = path.update(path.initial(), NavigationFix(a.point, "1F", 0.0, 1000))
        val end = path.update(start, NavigationFix(PlanPoint(a.point.x + .0005, corner.y + .00016), "1F", 0.0, 2000))
        assertEquals(0, end.offRouteSamples)
        assertEquals(corner.y, end.point!!.y, .0000001)
        val stroke = path.highlight.strokes(path.highlight.traces(end.metres)).single { !it.active }
        assertEquals(a.point, stroke.points.first())
        assertTrue(corner in stroke.points)
        assertTrue(end.point.distanceTo(stroke.points.last()) < .01)
    }

    @Test fun indoorDetourHistoryFollowsConnectedAisles() {
        val destination = route("east8@1F", "東W-56")
        val from = TourLocation(destination.pointAt(destination.length * .5), "1F")
        val to = TourLocation(destination.pointAt(destination.length), "1F")
        val link = requireNotNull(draft.trailBetween(from, to))
        assertEquals(from.point, link.points.first())
        assertEquals(to.point, link.points.last())
        val tables = venue.tables.filter { it.routingArea == venue.byId.getValue("東W-56").routingArea }
        for ((a,b) in link.points.zipWithNext()) {
            val count = (a.distanceTo(b) / .25).toInt().coerceAtLeast(1)
            for (i in 0..count) assertFalse(tables.any { inside(a.interpolate(b, i.toDouble()/count), it.polygon) })
        }
        assertNull(draft.trailBetween(from, to.copy(level = "4F")))
    }

    @Test fun noisyFixesDisplayOnRouteUntilDeviationPersists() {
        val start = GuideNode("a", null, UiText("a"), "1F", PlanPoint(139.79, 35.63))
        val end = start.copy(id = "b", point = PlanPoint(139.79, 35.631))
        val path = TrackedRoute(GuideRoute(start, end, listOf(GuideStep(start, end, GuideKind.WALK, UiText(""))), 1))
        val fix = NavigationFix(PlanPoint(139.79005, 35.63015), "1F", 90.0, 1_000)
        val matched = path.update(path.initial(), fix)
        assertEquals(start.point.x, matched.point!!.x, 1e-8)
        assertEquals(fix.point.y, matched.point.y, 1e-8)
        val away = fix.copy(point = PlanPoint(139.7904, fix.point.y))
        var progress = path.update(matched, away.copy(timeMillis = 2_000))
        assertEquals(matched.point, progress.point)
        progress = path.update(progress, away.copy(timeMillis = 3_000))
        progress = path.update(progress, away.copy(timeMillis = 4_000))
        assertTrue(progress.offRoute)
        assertEquals(away.point, progress.point)
    }

    @Test fun crossingGeometryCannotJumpToMuchLaterSegment() {
        val a = GuideNode("a", null, UiText("a"), "1F", PlanPoint(139.79, 35.63))
        val points = listOf(a.point, PlanPoint(139.79, 35.632), PlanPoint(139.792, 35.632), PlanPoint(139.792, 35.63), a.point, PlanPoint(139.789, 35.63))
        val b = a.copy(id = "b", point = points.last())
        val path = TrackedRoute(GuideRoute(a, b, listOf(GuideStep(a, b, GuideKind.WALK, UiText(""), points)), 1))
        val state = path.update(path.initial(), NavigationFix(a.point, "1F", 0.0, 1000))
        assertTrue(state.metres < 1)
        assertFalse(state.arrived)
    }

    @Test fun indoorRouteAvoidsTablesAndStopsBesideDestination() {
        listOf("東A-01", "東B-01", "東N-60", "東U-48", "東V-01", "東W-56", "東Z-56").forEach { id ->
            val table = venue.byId.getValue(id)
            val leg = route("${table.routingArea}@1F", id).route.steps.single()
            assertTrue(leg.geometry.size > 1)
            assertTrue(leg.geometry.last().distanceTo(table.center) < 4)
            val obstacles = venue.tables.filter { it.routingArea == table.routingArea }
            leg.geometry.zipWithNext().forEach { (a, b) ->
                val count = (a.distanceTo(b) / .25).toInt().coerceAtLeast(1)
                for (i in 0..count) {
                    val p = a.interpolate(b, i.toDouble() / count)
                    assertTrue("$id path leaves its hall", inside(p, venue.halls.single { it.id == table.routingArea }.polygon))
                    assertFalse("$id path crosses a table", obstacles.any { inside(p, it.polygon) })
                }
            }
        }
    }

    @Test fun w56ApproachHasAisleTurnsInsteadOfRepeatedGridStairSteps() {
        val geometry = route("east8@1F", "東W-56").route.steps.single().geometry
        assertTrue("W-56 still has ${geometry.size} grid corners", geometry.size <= 12)
        println("W-56 approach: ${geometry.size} points, ${geometry.zipWithNext().sumOf { (a, b) -> a.distanceTo(b) }} metres")
    }
    private fun inside(p: PlanPoint, polygon: List<PlanPoint>): Boolean {
        var result = false
        polygon.indices.forEach { i ->
            val a = polygon[i]; val b = polygon[(i + 1) % polygon.size]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) result = !result
        }
        return result
    }

    @Test fun savedNavigationRestoresProgressAndCameraMode() {
        val old = NavigationState(RouteProgress(40.0, 2, PlanPoint(139.79, 35.63), "2F", 90.0), follow = false)
        assertEquals(old, NavigationState.decode(old.encode()))
    }

    @Test fun everyPublishedTableHasAConnectedDraftApproach() {
        venue.tables.forEach { table ->
            val path = route("${table.routingArea}@1F", table.id)
            assertTrue("No approach to ${table.id}", path.segments.isNotEmpty() || path.route.origin.point.distanceTo(path.route.destination.point) < .01)
            assertTrue(path.route.destination.point.distanceTo(table.center) < 4)
        }
    }

    @Test fun boothArrivalWithSidewaysDriftWorksWhenStoppingOrWalkingPast() {
        val start = GuideNode("start", null, UiText("start"), "1F", PlanPoint(139.79, 35.63))
        fun routeTo(northMetres: Double): TrackedRoute {
            val booth = start.copy(id = "booth", point = start.point.copy(y = start.point.y + northMetres / 111320))
            return TrackedRoute(GuideRoute(start, booth, listOf(GuideStep(start, booth, GuideKind.BOOTH, UiText(""))), 1))
        }
        fun replay(path: TrackedRoute, distances: List<Int>, offset: Int, accuracy: Double = 9.0): RouteProgress {
            var progress = path.initial()
            distances.forEachIndexed { i, north ->
                val point = PlanPoint(start.point.x + offset / longitudeScale(start.point.y), start.point.y + north / 111320.0)
                progress = path.update(progress, NavigationFix(point, "1F", 0.0, (i + 1) * 1000L, accuracy))
            }
            return progress
        }
        val path = routeTo(30.0)
        val approach = listOf(0, 6, 12, 18, 24)
        assertFalse(replay(path, approach + listOf(26, 26, 26), 6).arrived)
        assertFalse(replay(path, approach + listOf(30, 30, 30), 12).arrived)
        assertFalse(replay(path, approach + listOf(30, 30, 30), 6, accuracy = 2.0).arrived)
        assertFalse(replay(routeTo(3.0), listOf(3, 3, 3), 6).arrived)
        assertTrue("Stationary with a 6 m lateral bias", replay(path, approach + listOf(30, 30, 30), 6).arrived)
        assertTrue("Walking past with a 6 m lateral bias", replay(path, approach + listOf(28, 30, 32), 6).arrived)
    }

    @Test fun startingBesideDestinationStillRequiresThreeValidFixes() {
        val path = route("east7@1F", "東Q-01")
        assertEquals(0.0, path.length, .01)
        val source = MockNavigationPositionSource(path)
        var progress = path.initial()
        repeat(3) { i ->
            progress = path.update(progress, source.sample(0.0, 100L + i, 1.35))
            assertEquals(i == 2, progress.arrived)
        }
    }
}
