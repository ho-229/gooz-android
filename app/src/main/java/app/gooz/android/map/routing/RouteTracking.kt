package app.gooz.android.map.routing

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.PlanPoint
import kotlin.math.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

private const val METRES_LAT = 111320.0
internal fun longitudeScale(latitude: Double) = METRES_LAT * cos(Math.toRadians(latitude))
fun PlanPoint.distanceTo(other: PlanPoint) = hypot((other.x - x) * longitudeScale((other.y + y) / 2), (other.y - y) * METRES_LAT)
fun PlanPoint.interpolate(other: PlanPoint, fraction: Double) = PlanPoint(x + (other.x - x) * fraction, y + (other.y - y) * fraction)
fun PlanPoint.bearingTo(other: PlanPoint) = (Math.toDegrees(atan2((other.x - x) * longitudeScale((other.y + y) / 2), (other.y - y) * METRES_LAT)) + 360) % 360

data class NavigationFix(val point: PlanPoint, val level: String, val bearing: Double, val timeMillis: Long,
    val accuracyMetres: Double = 3.0, val speedMetresPerSecond: Double = 1.35)
data class PathSegment(val a: PlanPoint, val b: PlanPoint, val level: String, val endLevel: String,
    val step: Int, val start: Double, val length: Double, val floorChange: Boolean) {
    val end get() = start + length
}
@Serializable
data class RouteProgress(val metres: Double = 0.0, val step: Int = 0, val point: PlanPoint? = null,
    val level: String = "", val bearing: Double = 0.0, @Transient val lastTime: Long = -1,
    @Transient val offRouteSamples: Int = 0, @Transient val arrivalSamples: Int = 0, val arrived: Boolean = false,
    val seekingWalkway: Boolean = false) {
    val offRoute get() = offRouteSamples >= 3
}
enum class Maneuver { ARRIVE, OFF_ROUTE, CHANGE_FLOOR, RIGHT, LEFT, DESTINATION, JOIN_WALKWAY }
data class RouteCue(val maneuver: Maneuver, val instruction: UiText, val distance: Double)

/** Route geometry and location matching are independent of Compose, MapLibre and the position provider. */
class TrackedRoute(val route: GuideRoute) {
    val segments: List<PathSegment> = buildList {
        var distance = 0.0
        route.steps.forEachIndexed { index, step ->
            val points = step.geometry.ifEmpty { listOf(step.from.point, step.to.point) }
            val pairs = if (step.kind == GuideKind.FLOOR) listOf(points.first() to points.last()) else points.zipWithNext()
            pairs.forEach { (a, b) ->
                val length = if (step.kind == GuideKind.FLOOR) max(12.0, a.distanceTo(b)) else a.distanceTo(b)
                if (length > .01) {
                    add(PathSegment(a, b, step.from.level, step.to.level, index, distance, length, step.kind == GuideKind.FLOOR))
                    distance += length
                }
            }
        }
    }
    val length = segments.lastOrNull()?.end ?: 0.0
    val highlight by lazy { RouteHighlight(this) }
    private val walkwayStart = route.steps.firstOrNull()?.takeIf { it.kind == GuideKind.OUTDOOR }?.geometry?.firstOrNull()
    fun remaining(progress: RouteProgress = initial()) = (length - progress.metres).coerceAtLeast(0.0) +
        (if (progress.seekingWalkway && walkwayStart != null) progress.point?.distanceTo(walkwayStart) ?: 0.0 else 0.0)
    fun initial() = RouteProgress(point = route.origin.point, level = route.origin.level,
        bearing = segments.firstOrNull()?.let { it.a.bearingTo(it.b) } ?: 0.0,
        seekingWalkway = walkwayStart != null && route.origin.point.distanceTo(walkwayStart) > 8)
    fun pointAt(metres: Double): PlanPoint {
        val segment = segments.firstOrNull { it.end > metres } ?: segments.lastOrNull() ?: return route.destination.point
        return segment.a.interpolate(segment.b, ((metres - segment.start) / segment.length).coerceIn(0.0, 1.0))
    }

    /** Rejects stale/inaccurate fixes and limits forward jumps at crossing or stacked paths. */
    fun update(previous: RouteProgress, fix: NavigationFix): RouteProgress {
        if (previous.arrived || fix.timeMillis <= previous.lastTime || !fix.point.x.isFinite() || !fix.point.y.isFinite() ||
            !fix.accuracyMetres.isFinite() || fix.accuracyMetres !in 0.0..25.0) return previous
        if (segments.isEmpty()) {
            val atEnd = fix.level == route.destination.level && fix.point.distanceTo(route.destination.point) <= 4.0
            val samples = if (atEnd) previous.arrivalSamples + 1 else 0
            return previous.copy(point = fix.point, level = fix.level, bearing = fix.bearing, lastTime = fix.timeMillis,
                offRouteSamples = if (atEnd) 0 else previous.offRouteSamples + 1, arrivalSamples = samples, arrived = samples >= 3)
        }
        val elapsed = if (previous.lastTime < 0) 1.0 else ((fix.timeMillis - previous.lastTime) / 1000.0).coerceIn(0.0, 45.0)
        val anchor = pointAt(previous.metres)
        val displacement = anchor.distanceTo(fix.point)
        val estimatedTravel = fix.speedMetresPerSecond.coerceIn(0.0, 100.0) * elapsed
        // Sparse fixes can move several aisles at once. Near a loop, favor the earlier traversal.
        val ahead = (max(estimatedTravel * 2, displacement * 1.7) + 18).coerceIn(45.0, 280.0)
        val tolerance = if (previous.seekingWalkway) max(10.0, fix.accuracyMetres * 1.5)
            else (fix.accuracyMetres + 18).coerceIn(22.0, 42.0)
        val transfer = segments.firstOrNull { it.floorChange && it.end > previous.metres && it.level == fix.level }
        val until = min(previous.metres + ahead, transfer?.end ?: length)
        val candidates = segments.filter { (if (previous.seekingWalkway) it.step == segments.first().step else it.end >= previous.metres - tolerance && it.start < until) &&
            (fix.level == it.level || (it.floorChange && fix.level == it.endLevel)) }.map { segment ->
            val longitudeScale = longitudeScale(segment.a.y)
            val dx = (segment.b.x - segment.a.x) * longitudeScale; val dy = (segment.b.y - segment.a.y) * METRES_LAT
            val px = (fix.point.x - segment.a.x) * longitudeScale; val py = (fix.point.y - segment.a.y) * METRES_LAT
            val projectedFraction = if (dx * dx + dy * dy < .001) 0.0 else ((px * dx + py * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            val fraction = if (segment.floorChange) { if (fix.level == segment.endLevel) 1.0 else projectedFraction.coerceAtMost(.89) } else projectedFraction
            val projected = segment.a.interpolate(segment.b, fraction)
            Triple(segment, segment.start + fraction * segment.length, projected)
        }
        val nearest = candidates.filter { (_, metres, point) ->
            point.distanceTo(fix.point) <= tolerance &&
                (previous.seekingWalkway || metres in (previous.metres - tolerance)..until)
        }.minByOrNull { (_, metres, point) -> point.distanceTo(fix.point) + if (previous.seekingWalkway) 0.0 else abs(metres - previous.metres) * .05 }
        if (nearest == null) {
            val holdMatch = !previous.seekingWalkway && previous.lastTime >= 0 && previous.level == fix.level && previous.offRouteSamples < 2
            return previous.copy(point = if (holdMatch) previous.point else fix.point, level = fix.level, bearing = fix.bearing, lastTime = fix.timeMillis,
                offRouteSamples = if (previous.seekingWalkway) 0 else previous.offRouteSamples + 1, arrivalSamples = 0)
        }
        val metres = max(previous.metres, nearest.second).coerceAtMost(length)
        val destination = segments.lastOrNull()?.b ?: route.destination.point
        // After a substantial approach, allow lateral drift at a booth. Short hops between
        // neighbouring booths keep the tighter radius so the same fixes cannot clear both.
        val arrivalRadius = if (route.steps.last().kind == GuideKind.BOOTH && previous.metres >= 12.0)
            fix.accuracyMetres.coerceIn(4.0, 8.0) else 4.0
        val atEnd = length - nearest.second <= 2.5 && fix.level == route.destination.level &&
            fix.point.distanceTo(destination) <= arrivalRadius
        val samples = if (atEnd) previous.arrivalSamples + 1 else 0
        return RouteProgress(metres, nearest.first.step, nearest.third, fix.level, fix.bearing, fix.timeMillis, 0, samples, samples >= 3)
    }

    fun nearbyTransfer(progress: RouteProgress): PathSegment? {
        if (progress.lastTime < 0 || progress.arrived || progress.offRoute || progress.seekingWalkway) return null
        return segments.firstOrNull { it.floorChange && it.level == progress.level &&
            progress.metres >= it.start - 6 && progress.metres < it.end && progress.point?.distanceTo(it.a)?.let { d ->
                d <= 12 || progress.step == it.step
            } == true }
    }

    fun cue(progress: RouteProgress): RouteCue {
        if (progress.seekingWalkway && walkwayStart != null) return RouteCue(Maneuver.JOIN_WALKWAY, UiText(R.string.nav_join_walkway),
            progress.point?.distanceTo(walkwayStart) ?: 0.0)
        if (progress.arrived) return RouteCue(Maneuver.ARRIVE, UiText(R.string.text_arrived_at_136, route.destination.name), 0.0)
        if (progress.offRoute) return RouteCue(Maneuver.OFF_ROUTE, UiText(R.string.text_off_route_return_to_the_route), 0.0)
        val current = segments.indexOfFirst { it.end > progress.metres + .1 }.takeIf { it >= 0 } ?: segments.lastIndex
        if (current < 0) return RouteCue(Maneuver.ARRIVE, UiText(R.string.text_you_are_at_the_destination), 0.0)
        val active = segments[current]
        if (active.floorChange) return RouteCue(Maneuver.CHANGE_FLOOR, UiText(R.string.text_go_to, active.endLevel), max(0.0, active.start - progress.metres))
        for (index in current until segments.lastIndex) {
            val a = segments[index]; val b = segments[index + 1]
            if (b.floorChange) return RouteCue(Maneuver.CHANGE_FLOOR, UiText(R.string.text_go_to_140, b.endLevel), max(0.0, b.start - progress.metres))
            if (a.length < 2 || b.length < 2) continue
            val turn = ((b.a.bearingTo(b.b) - a.a.bearingTo(a.b) + 540) % 360) - 180
            if (abs(turn) >= 32) return RouteCue(if (turn > 0) Maneuver.RIGHT else Maneuver.LEFT, if (turn > 0) UiText(R.string.text_turn_right) else UiText(R.string.text_turn_left), max(0.0, a.end - progress.metres))
        }
        return RouteCue(Maneuver.DESTINATION, UiText(R.string.text_arrive_at, route.destination.name), remaining(progress))
    }

    fun lines(from: Double, to: Double): List<List<PlanPoint>> = segments.filter { !it.floorChange && it.end > from && it.start < to }.map {
        listOf(it.a.interpolate(it.b, ((from - it.start) / it.length).coerceIn(0.0, 1.0)),
            it.a.interpolate(it.b, ((to - it.start) / it.length).coerceIn(0.0, 1.0)))
    }
}
