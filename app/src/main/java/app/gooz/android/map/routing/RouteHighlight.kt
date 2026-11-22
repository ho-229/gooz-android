package app.gooz.android.map.routing

import app.gooz.android.map.PlanPoint
import kotlin.math.max
import kotlin.math.min

data class RouteTrace(val a: PlanPoint, val b: PlanPoint, val level: String, val active: Boolean,
    val progress: Double = 0.0, val endProgress: Double = progress)

@kotlinx.serialization.Serializable
data class RouteStroke(val points: List<PlanPoint>, val level: String, val active: Boolean,
    val progress: Double, val endProgress: Double)

/** All horizontal geometry stays visible, including loops and repeated aisles. */
class RouteHighlight(private val path: TrackedRoute) {
    fun traces(metres: Double = 0.0, step: Int? = null): List<RouteTrace> {
        val position = metres.coerceIn(0.0, path.length)
        val remaining = (path.length - position).coerceAtLeast(.001)
        return path.segments.filterNot { it.floorChange }.flatMap { segment ->
            fun trace(start: Double, end: Double, active: Boolean): RouteTrace? = if (end - start < .001) null else RouteTrace(
                segment.a.interpolate(segment.b, ((start - segment.start) / segment.length).coerceIn(0.0, 1.0)),
                segment.a.interpolate(segment.b, ((end - segment.start) / segment.length).coerceIn(0.0, 1.0)), segment.level, active,
                ((start - position) / remaining).coerceIn(0.0, 1.0), ((end - position) / remaining).coerceIn(0.0, 1.0))
            listOfNotNull(trace(segment.start, min(position, segment.end), false),
                trace(max(position, segment.start), segment.end, step == null || segment.step == step))
        }
    }

    /** Keep corners inside a single polyline, so the renderer can join its offset edges. */
    fun strokes(traces: List<RouteTrace>): List<RouteStroke> = buildList {
        var first: RouteTrace? = null
        var previous: RouteTrace? = null
        var points = mutableListOf<PlanPoint>()
        fun flush() {
            first?.let { add(RouteStroke(points.toList(), it.level, it.active, it.progress, previous!!.endProgress)) }
        }
        traces.forEach { trace ->
            val last = previous
            if (last == null || last.level != trace.level || last.active != trace.active ||
                last.b.distanceTo(trace.a) > .001 || kotlin.math.abs(last.endProgress - trace.progress) > .000001) {
                flush()
                first = trace
                points = mutableListOf(trace.a)
            }
            points.add(trace.b)
            previous = trace
        }
        flush()
    }
}
