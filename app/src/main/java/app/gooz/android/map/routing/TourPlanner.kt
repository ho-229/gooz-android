package app.gooz.android.map.routing

import app.gooz.android.data.TourPlan
import app.gooz.android.data.TourStop
import app.gooz.android.data.VisitStatus
import app.gooz.android.map.VenueMap
import app.gooz.android.map.admission
import app.gooz.android.map.booths.MapClue

fun tourCandidates(clues: List<MapClue>, day: Int, includeUndated: Boolean = false) = clues
    .filter { it.day == day || (includeUndated && it.day == null) }.map { it.tableId }.distinct().sorted()

/** Nearest reachable stop by walkable route length; labels never participate in ordering. */
data class PreparedTour(val legs: List<TrackedRoute>, val path: TrackedRoute) {
    companion object {
        internal fun fromRoutes(routes: List<GuideRoute>): PreparedTour? {
            if (routes.isEmpty()) return null
            val combined = GuideRoute(routes.first().origin, routes.last().destination, routes.flatMap { it.steps }, routes.first().day)
            return PreparedTour(routes.map(::TrackedRoute), TrackedRoute(combined))
        }
    }

    fun index(destination: String) = legs.indexOfFirst { it.route.destination.id == destination }
    fun completedBefore(destination: String) = legs.take(index(destination).coerceAtLeast(0)).sumOf { it.length }
}

class TourPlanner(private val venue: VenueMap, private val navigator: VenueNavigator, private val geometry: RouteGeometry) {
    fun leg(from: String, to: String, day: Int) = geometry.between(navigator, from, to, day)
    fun order(plan: TourPlan, day: Int, location: TourLocation? = null): TourPlan {
        val remaining = plan.pending.toMutableList()
        val ordered = mutableListOf<TourStop>()
        // Before admission, the walk to the ticket gate is shared by every candidate.
        val indoorStart = location?.takeIf { plan.admission(venue, day) == null || geometry.containsLocation(navigator, it) }
        var from = plan.resumeId ?: plan.entryId
        while (remaining.isNotEmpty()) {
            val firstLocation = indoorStart.takeIf { ordered.isEmpty() }
            val point = firstLocation?.point ?: venue.byId[from]?.center ?: geometry.node(navigator.byId.getValue(from)).point
            var best: TourStop? = null; var distance = Double.POSITIVE_INFINITY
            // Straight-line distance minus both table approaches is a lower bound, not the route cost.
            for (candidate in remaining.sortedWith(compareBy<TourStop> { point.distanceTo(venue.byId.getValue(it.tableId).center) }.thenBy { it.tableId })) {
                if (point.distanceTo(venue.byId.getValue(candidate.tableId).center) - 8 > distance) break
                val cost = TrackedRoute(if (firstLocation != null) geometry.fromLocation(navigator, firstLocation, candidate.tableId, day) else leg(from, candidate.tableId, day)).remaining()
                if (cost < distance) { distance = cost; best = candidate }
            }
            val next = checkNotNull(best)
            ordered += next; remaining.remove(next); from = next.tableId
        }
        val sorted = ordered.iterator()
        return plan.copy(stops = plan.stops.map { if (it.status == VisitStatus.PENDING) sorted.next() else it })
    }
    fun prepare(plan: TourPlan, day: Int, location: TourLocation? = null, legOrigins: Map<String, TourLocation> = emptyMap()): PreparedTour? {
        var from = plan.resumeId ?: plan.entryId
        val legs = plan.pending.mapIndexed { index, stop ->
            val start = legOrigins[stop.tableId] ?: location.takeIf { index == 0 }
            (if (start != null) geometry.fromLocation(navigator, start, stop.tableId, day, plan.admission(venue, day)?.nodeId)
             else leg(from, stop.tableId, day)).also { from = stop.tableId }
        }
        return PreparedTour.fromRoutes(legs)
    }
    fun preview(plan: TourPlan, day: Int, location: TourLocation? = null) = prepare(plan, day, location)?.path?.route
}
