package app.gooz.android.map

import app.gooz.android.R
import app.gooz.android.i18n.*
import kotlin.math.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

private const val METRES_LAT = 111320.0
internal fun longitudeScale(latitude: Double) = METRES_LAT * cos(Math.toRadians(latitude))
fun PlanPoint.distanceTo(other: PlanPoint) = hypot((other.x - x) * longitudeScale((other.y + y) / 2), (other.y - y) * METRES_LAT)
fun PlanPoint.interpolate(other: PlanPoint, fraction: Double) = PlanPoint(x + (other.x - x) * fraction, y + (other.y - y) * fraction)
fun PlanPoint.bearingTo(other: PlanPoint) = (Math.toDegrees(atan2((other.x - x) * longitudeScale((other.y + y) / 2), (other.y - y) * METRES_LAT)) + 360) % 360
private fun navigationLevel(level: String) = when (level) { "站外地面" -> "1F"; "站外平台" -> "2F"; else -> level }

data class NavigationFix(val point: PlanPoint, val level: String, val bearing: Double, val timeMillis: Long,
    val accuracyMetres: Double = 3.0, val speedMetresPerSecond: Double = 1.35, val simulated: Boolean = false)
data class PathSegment(val a: PlanPoint, val b: PlanPoint, val level: String, val endLevel: String,
    val step: Int, val start: Double, val length: Double, val floorChange: Boolean) {
    val end get() = start + length
}
@Serializable
data class RouteProgress(val metres: Double = 0.0, val step: Int = 0, val point: PlanPoint? = null,
    val level: String = "", val bearing: Double = 0.0, @Transient val lastTime: Long = -1,
    @Transient val offRouteSamples: Int = 0, @Transient val arrivalSamples: Int = 0, val arrived: Boolean = false) {
    val offRoute get() = offRouteSamples >= 3
}
enum class Maneuver { ARRIVE, OFF_ROUTE, CHANGE_FLOOR, RIGHT, LEFT, DESTINATION }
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
                    add(PathSegment(a, b, navigationLevel(step.from.level), navigationLevel(step.to.level), index, distance, length, step.kind == GuideKind.FLOOR))
                    distance += length
                }
            }
        }
    }
    val length = segments.lastOrNull()?.end ?: 0.0
    val highlight by lazy { RouteHighlight(this) }
    fun remaining(progress: RouteProgress) = (length - progress.metres).coerceAtLeast(0.0)
    fun initial() = RouteProgress(point = route.origin.point, level = navigationLevel(route.origin.level),
        bearing = segments.firstOrNull()?.let { it.a.bearingTo(it.b) } ?: 0.0)
    fun pointAt(metres: Double): PlanPoint {
        val segment = segments.firstOrNull { it.end > metres } ?: segments.lastOrNull() ?: return route.destination.point
        return segment.a.interpolate(segment.b, ((metres - segment.start) / segment.length).coerceIn(0.0, 1.0))
    }

    /** Rejects stale/inaccurate fixes and limits forward jumps at crossing or stacked paths. */
    fun update(previous: RouteProgress, fix: NavigationFix): RouteProgress {
        if (previous.arrived || fix.timeMillis <= previous.lastTime || !fix.point.x.isFinite() || !fix.point.y.isFinite() ||
            !fix.accuracyMetres.isFinite() || fix.accuracyMetres !in 0.0..25.0) return previous
        if (segments.isEmpty()) {
            val atEnd = fix.level == navigationLevel(route.destination.level) && fix.point.distanceTo(route.destination.point) <= 4.0
            val samples = if (atEnd) previous.arrivalSamples + 1 else 0
            return previous.copy(point = fix.point, level = fix.level, bearing = fix.bearing, lastTime = fix.timeMillis,
                offRouteSamples = if (atEnd) 0 else previous.offRouteSamples + 1, arrivalSamples = samples, arrived = samples >= 3)
        }
        val elapsed = if (previous.lastTime < 0) 1.0 else ((fix.timeMillis - previous.lastTime) / 1000.0).coerceIn(0.0, 5.0)
        val ahead = max(35.0, fix.speedMetresPerSecond.coerceIn(0.0, 100.0) * elapsed * 2 + 15)
        val candidates = segments.filter { it.end >= previous.metres - 8 && it.start <= previous.metres + ahead &&
            (fix.level == it.level || (it.floorChange && fix.level == it.endLevel)) }.map { segment ->
            val longitudeScale = longitudeScale(segment.a.y)
            val dx = (segment.b.x - segment.a.x) * longitudeScale; val dy = (segment.b.y - segment.a.y) * METRES_LAT
            val px = (fix.point.x - segment.a.x) * longitudeScale; val py = (fix.point.y - segment.a.y) * METRES_LAT
            val projectedFraction = if (dx * dx + dy * dy < .001) 0.0 else ((px * dx + py * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            val fraction = if (segment.floorChange) { if (fix.level == segment.endLevel) 1.0 else projectedFraction.coerceAtMost(.89) } else projectedFraction
            val projected = segment.a.interpolate(segment.b, fraction)
            Triple(segment, segment.start + fraction * segment.length, projected)
        }
        val nearest = candidates.minByOrNull { (_, metres, point) -> point.distanceTo(fix.point) + abs(metres - previous.metres) * .025 }
        val tolerance = max(10.0, fix.accuracyMetres * 1.5)
        if (nearest == null || nearest.third.distanceTo(fix.point) > tolerance || nearest.second > previous.metres + ahead) {
            return previous.copy(point = fix.point, level = fix.level, bearing = fix.bearing, lastTime = fix.timeMillis,
                offRouteSamples = previous.offRouteSamples + 1, arrivalSamples = 0)
        }
        val metres = max(previous.metres, nearest.second).coerceAtMost(length)
        val destination = segments.lastOrNull()?.b ?: route.destination.point
        val atEnd = length - metres <= 2.5 && fix.level == navigationLevel(route.destination.level) && fix.point.distanceTo(destination) <= 4.0
        val samples = if (atEnd) previous.arrivalSamples + 1 else 0
        return RouteProgress(metres, nearest.first.step, nearest.third, fix.level, fix.bearing, fix.timeMillis, 0, samples, samples >= 3)
    }

    fun cue(progress: RouteProgress): RouteCue {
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

interface NavigationPositionSource { fun sample(distance: Double, timeMillis: Long, speed: Double): NavigationFix }

/** Debug-only provider. It emits the same fix type a future GPS/indoor provider will use. */
class MockNavigationPositionSource(private val path: TrackedRoute) : NavigationPositionSource {
    /** Simulation already knows the travelled distance. Matching that position back onto
     * overlapping/floor-change geometry loses progress and can make it look stationary. */
    fun progress(distance: Double, timeMillis: Long, speed: Double): RouteProgress {
        val metres = distance.coerceIn(0.0, path.length)
        val fix = sample(metres, timeMillis, speed)
        val segment = path.segments.firstOrNull { it.end > metres } ?: path.segments.lastOrNull()
        return RouteProgress(metres, segment?.step ?: 0, fix.point, fix.level, fix.bearing,
            timeMillis, arrived = metres >= path.length)
    }
    override fun sample(distance: Double, timeMillis: Long, speed: Double): NavigationFix {
        val segment = path.segments.firstOrNull { it.end > distance } ?: path.segments.lastOrNull()
        if (segment == null) return NavigationFix(path.route.destination.point, navigationLevel(path.route.destination.level), 0.0, timeMillis, simulated = true)
        val fraction = ((distance - segment.start) / segment.length).coerceIn(0.0, 1.0)
        return NavigationFix(segment.a.interpolate(segment.b, fraction),
            if (segment.floorChange && fraction >= .9) segment.endLevel else segment.level,
            segment.a.bearingTo(segment.b), timeMillis, speedMetresPerSecond = speed, simulated = true)
    }
}
