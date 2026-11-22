package app.gooz.android

import app.gooz.android.map.routing.*

class MockNavigationPositionSource(private val path: TrackedRoute) {
    /** Simulation already knows the travelled distance. Matching that position back onto
     * overlapping/floor-change geometry loses progress and can make it look stationary. */
    fun progress(distance: Double, timeMillis: Long, speed: Double): RouteProgress {
        val metres = distance.coerceIn(0.0, path.length)
        val fix = sample(metres, timeMillis, speed)
        val segment = path.segments.firstOrNull { it.end > metres } ?: path.segments.lastOrNull()
        return RouteProgress(metres, segment?.step ?: 0, fix.point, fix.level, fix.bearing,
            timeMillis, arrived = metres >= path.length)
    }
    fun sample(distance: Double, timeMillis: Long, speed: Double): NavigationFix {
        val segment = path.segments.firstOrNull { it.end > distance } ?: path.segments.lastOrNull()
        if (segment == null) return NavigationFix(path.route.destination.point, path.route.destination.level, 0.0, timeMillis)
        val fraction = ((distance - segment.start) / segment.length).coerceIn(0.0, 1.0)
        return NavigationFix(segment.a.interpolate(segment.b, fraction),
            if (segment.floorChange && fraction >= .9) segment.endLevel else segment.level,
            segment.a.bearingTo(segment.b), timeMillis, speedMetresPerSecond = speed)
    }
}
