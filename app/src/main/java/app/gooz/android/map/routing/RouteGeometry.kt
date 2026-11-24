package app.gooz.android.map.routing

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.*
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject

/** Walkable route geometry supplied by the venue package. */
class RouteGeometry private constructor(private val venue: VenueMap, private val paths: Map<Pair<String, String>, List<PlanPoint>>,
    private val entries: Map<String, PlanPoint>, private val gridCells: Map<String, Double>, internal val outdoor: OutdoorWalk?) {
    private val indoor = ConcurrentHashMap<String, IndoorPathfinder>()
    private val snapped = ConcurrentHashMap<String, PlanPoint>()
    private fun pathfinder(hall: String) = indoor.computeIfAbsent(hall) { IndoorPathfinder(venue, it, gridCells[it] ?: .75) }
    private fun entry(hall: String) = snapped.computeIfAbsent(hall) { pathfinder(it).snap(entries.getValue(it)) }
    private val approaches = ConcurrentHashMap<String, List<PlanPoint>>()
    private fun approach(table: VenueTable) = approaches.computeIfAbsent(table.id) { requireNotNull(table.routingArea).let { area -> pathfinder(area).path(entry(area), table) } }
    fun node(node: GuideNode) = node.placeId?.takeIf { it in entries }?.let { node.copy(point = entry(it)) } ?: node
    private fun locationHall(location: TourLocation) = venue.halls.firstOrNull {
        it.id in entries && !it.closed && location.level == it.level && location.point.insidePolygon(it.polygon)
    }
    private data class Connection(val node: GuideNode, val points: List<PlanPoint>)
    private fun locationConnections(navigator: VenueNavigator, location: TourLocation, snapEntries: Boolean = true, outdoorOnly: Boolean = false): List<Connection> {
        fun anchor(node: GuideNode) = if (snapEntries) node(node) else
            entries[node.placeId]?.let { node.copy(point = it) } ?: node
        val controlled = venue.admissions.isNotEmpty() && navigator.publicNodes.isNotEmpty()
        val gates = venue.admissions.map { it.nodeId }.toSet()
        val candidates = navigator.edges.filter { edge ->
            if (!controlled) (edge.kind == GuideKind.OUTDOOR) == outdoorOnly
            else if (outdoorOnly) edge.beforeAdmission
            else !edge.beforeAdmission && edge.from !in gates && edge.to !in gates
        }.flatMap { edge ->
            val rawFrom = navigator.byId.getValue(edge.from); val rawTo = navigator.byId.getValue(edge.to)
            if (venue.halls.any { it.closed && it.id in listOf(rawFrom.placeId, rawTo.placeId) } ||
                (rawFrom.level != location.level && rawTo.level != location.level)) return@flatMap emptyList()
            val from = anchor(rawFrom); val to = anchor(rawTo)
            if (edge.kind == GuideKind.FLOOR) listOf(from, to).filter { it.level == location.level }
                .map { Connection(it, listOf(it.point)) }
            else if (from.level != location.level || to.level != location.level) emptyList()
            else {
                val points = (listOf(from.point) + (paths[from.id to to.id] ?: paths[to.id to from.id]?.reversed() ?: edge.geometry) + to.point).distinct()
                val closest = points.zipWithNext().mapIndexed { i, (a, b) -> i to location.point.projectOn(a, b) }.minByOrNull { it.second.distanceTo(location.point) }
                if (closest == null || controlled && !outdoorOnly && listOf(from,to).any { it.id in navigator.publicNodes && it.point.distanceTo(location.point) < 8 }) emptyList() else {
                    val (i, p) = closest
                    listOf(Connection(from, (points.take(i + 1) + p).reversed()), Connection(to, listOf(p) + points.drop(i + 1)))
                }
            }
        }.filter { connection -> venue.halls.none { it.id == connection.node.placeId && it.closed } }
        val distance = candidates.minOfOrNull { it.points.first().distanceTo(location.point) } ?: return emptyList()
        // Only join the nearest known corridor, never cut across a building to a different corridor.
        return candidates.filter { it.points.first().distanceTo(location.point) <= distance + .5 && (outdoorOnly || distance <= if (controlled) 8 else 25) }
    }
    fun containsLocation(navigator: VenueNavigator, location: TourLocation) =
        // Containment must not build any routing grids on the UI thread. The 25 m corridor
        // tolerance is much larger than the sub-metre adjustment used for an entry's path.
        locationHall(location) != null || (outdoor?.withinSite(location.point) != false && locationConnections(navigator, location, snapEntries = false).isNotEmpty())

    /** Reconstruct short gaps between matched positions only where the aisle geometry is known. */
    internal fun trailBetween(from: TourLocation, to: TourLocation): RouteStroke? {
        val gap = from.point.distanceTo(to.point)
        if (from.level != to.level || gap !in .1..100.0) return null
        val hall = locationHall(from) ?: return null
        if (locationHall(to)?.id != hall.id) return null
        val points = pathfinder(hall.id).trailBetween(from.point, to.point) ?: return null
        if (points.zipWithNext().sumOf { (a, b) -> a.distanceTo(b) } > gap * 2 + 10) return null
        return RouteStroke(points, from.level, false, 0.0, 0.0)
    }

    fun fromLocation(navigator: VenueNavigator, location: TourLocation, toId: String, day: Int, admission: String? = null): GuideRoute {
        requireUi(venue.contains(location.point)) { UiText(R.string.nav_outside_coverage) }
        val target = venue.byId[toId]
        requireUi(target == null || day in target.days) { UiText(R.string.text_is_closed_on_this_day, toId) }
        fun routeFrom(nodeId: String, destination: String = toId): GuideRoute {
            val node = navigator.byId[destination] ?: return between(navigator, nodeId, destination, day)
            val plan = navigator.path(venue, navigator.byId.getValue(nodeId), node, day)
            return complete(plan.route ?: errorUi(requireNotNull(plan.error)))
        }
        val hall = locationHall(location)
        if (hall != null) {
            val points = if (target != null && hall.id == target.routingArea && target.approachNodeId == null) pathfinder(hall.id).path(location.point, target)
                else pathfinder(hall.id).path(location.point, entry(hall.id))
            val origin = GuideNode("current-location", hall.id, UiText(R.string.text_current_location), location.level, points.first())
            if (target != null && hall.id == target.routingArea && target.approachNodeId == null) {
                val destination = GuideNode(toId, target.routingArea, UiText(target.label), target.level, points.last())
                return GuideRoute(origin, destination, listOf(GuideStep(origin, destination, GuideKind.BOOTH, UiText(R.string.text_follow_the_aisle_to, toId), points)), day)
            }
            val rest = routeFrom(navigator.targets(venue, hall.id).single { it.level == hall.level }.id)
            return rest.copy(origin = origin, steps = listOf(GuideStep(origin, rest.origin, GuideKind.WALK, UiText(R.string.text_head_to_the_hall_connection), points)) + rest.steps)
        }
        val outside = !containsLocation(navigator, location)
        if (outside && venue.admissions.isNotEmpty()) {
            val publicDestination = toId.takeIf { it in navigator.publicNodes }
            return preAdmissionRoutes(navigator, location, day, admission, publicDestination).mapNotNull { prefix ->
                val last = runCatching { routeFrom(prefix.destination.id) }.getOrNull() ?: return@mapNotNull null
                last.copy(origin = prefix.origin, steps = prefix.steps + last.steps)
            }.minByOrNull { TrackedRoute(it).remaining() } ?: errorUi(UiText(R.string.text_no_connected_route_near_your_location))
        }
        val connections = locationConnections(navigator, location, outdoorOnly = outside)
        return connections.mapNotNull { connection -> runCatching {
            val rest = routeFrom(connection.node.id)
            val origin = GuideNode("current-location", connection.node.placeId, UiText(R.string.text_current_location), location.level, if (outside) location.point else connection.points.first())
            val points = connection.points
            val step = GuideStep(origin, rest.origin, if (outside) GuideKind.OUTDOOR else GuideKind.WALK,
                UiText(R.string.text_continue_along_this_passage), points)
            rest.copy(origin = origin, steps = listOf(step) + rest.steps)
        }.getOrNull() }.minByOrNull { TrackedRoute(it).remaining() } ?: errorUi(UiText(R.string.text_no_connected_route_near_your_location))
    }
    private fun preAdmissionRoutes(navigator: VenueNavigator, location: TourLocation, day: Int, admission: String?,
        publicDestination: String?): List<GuideRoute> {
        val gates = if (publicDestination != null) setOf(publicDestination) else venue.admissions.filter { day in it.days && (admission == null || it.nodeId == admission) }.map { it.nodeId }.toSet()
        val origin = GuideNode("current-location", null, UiText(R.string.text_current_location), location.level, location.point)
        fun publicPath(from: GuideNode, to: String): GuideRoute? = navigator.path(venue, from,
            navigator.byId.getValue(to), day, publicOnly = true).route?.let(::complete)
        fun walk(from: GuideNode, to: GuideNode, points: List<PlanPoint>) =
            GuideStep(from, to, GuideKind.OUTDOOR, UiText(R.string.text_continue_along_this_passage), points)
        fun groundRoutes(from: GuideNode): List<GuideRoute> {
            val network = outdoor ?: return emptyList()
            val join = network.join(TourLocation(from.point, from.level), gates.takeIf { publicDestination == null }) ?: return emptyList()
            return network.approaches(join, admission).filter { publicDestination != null || it.gateId in gates }.mapNotNull { approach ->
                val anchor = navigator.byId.getValue(approach.nodeId)
                val checkpoint = publicPath(anchor, publicDestination ?: approach.gateId) ?: return@mapNotNull null
                checkpoint.copy(origin = from, steps = listOf(walk(from, anchor, approach.path + anchor.point)) + checkpoint.steps)
            }
        }
        val routes = groundRoutes(origin).toMutableList()
        if (routes.isEmpty()) {
            for (connection in locationConnections(navigator, location, outdoorOnly = true)) {
                val start = connection.node
                val first = walk(origin, start, connection.points)
                val onFoot = gates.mapNotNull { publicPath(start, it) }
                routes += onFoot.map { it.copy(origin = origin, steps = listOf(first) + it.steps) }
                for (connector in outdoor?.connectors.orEmpty()) {
                    val link = publicPath(start, connector) ?: continue
                    routes += groundRoutes(link.destination).map { it.copy(origin = origin, steps = listOf(first) + link.steps + it.steps) }
                }
            }
        }
        // A floor without public paths can still start guidance to the mapped ground walkway.
        // Keep the actual starting floor until the first ground-level segment is reached.
        if (routes.isEmpty() && outdoor != null && origin.level != outdoor.level) {
            routes += groundRoutes(origin.copy(level = outdoor.level)).map { it.copy(origin = origin) }
        }
        if (routes.isEmpty() && outdoor == null) {
            // Indoor-only packages may map the ticket door but no public walk leading to it.
            for (id in gates) {
                val gate = navigator.byId.getValue(id)
                routes += GuideRoute(origin, gate, listOf(walk(origin, gate, listOf(gate.point))), day)
            }
        }
        return routes
    }

    fun between(navigator: VenueNavigator, fromId: String, toId: String, day: Int): GuideRoute {
        val fromTable = venue.byId[fromId]
        val toTable = venue.byId.getValue(toId)
        requireUi(day in toTable.days) { UiText(R.string.text_is_closed_on_this_day, toId) }
        fromTable?.approachNodeId?.let { start ->
            val leg = between(navigator, start, toId, day)
            return leg.copy(origin = leg.origin.copy(id = fromId, name = UiText(fromTable.label)))
        }
        if (fromTable != null) {
            val hall = requireNotNull(fromTable.routingArea)
            fun origin(point: PlanPoint) = GuideNode(fromId, hall, UiText(fromTable.label), fromTable.level, point)
            if (hall == toTable.routingArea && toTable.approachNodeId == null) {
                val finder = pathfinder(hall)
                val origin = origin(finder.tableApproach(entry(hall), fromTable))
                val points = finder.path(origin.point, toTable)
                val target = GuideNode(toId, toTable.routingArea, UiText(toTable.label), toTable.level, points.last())
                return GuideRoute(origin, target, listOf(GuideStep(origin, target, GuideKind.BOOTH, UiText(R.string.text_follow_the_aisle_to, toId), points)), day)
            }
            val approach = approach(fromTable)
            val origin = origin(approach.last())
            val rest = between(navigator, navigator.targets(venue, fromId).single().id, toId, day)
            return rest.copy(origin = origin, steps = listOf(GuideStep(origin, rest.origin, GuideKind.WALK,
                UiText(R.string.text_return_to_the_hall_connection), approach.reversed())) + rest.steps)
        }
        val session = GuideSession().begin(toId, day, navigator.targets(venue, toId).single().id).chooseOrigin(fromId)
        val plan = navigator.plan(venue, session)
        return complete(plan.route ?: errorUi(plan.error ?: UiText(R.string.text_no_connected_route_near_your_location)))
    }
    fun complete(route: GuideRoute): GuideRoute {
        val origin = node(route.origin)
        val steps = route.steps.map { step ->
            val from = node(step.from); var to = if (step.kind == GuideKind.BOOTH) step.to else node(step.to)
            val geometry = if (step.kind == GuideKind.BOOTH) {
                val table = venue.byId.getValue(to.id)
                if (table.approachNodeId != null) listOf(from.point, to.point) else approach(table).also { to = to.copy(point = it.last()) }
            } else {
                val middle = paths[from.id to to.id] ?: paths[to.id to from.id]?.reversed()
                    ?: step.geometry.takeIf { it.isNotEmpty() }
                    ?: if (step.kind == GuideKind.FLOOR) listOf(from.point, to.point) else errorUi(UiText(R.string.route_section_unavailable))
                (listOf(from.point) + middle + to.point).fold(emptyList<PlanPoint>()) { acc, p -> if (acc.lastOrNull() == p) acc else acc + p }
            }
            step.copy(from = from, to = to, geometry = geometry)
        }
        return route.copy(origin = origin, destination = steps.lastOrNull()?.to ?: node(route.destination), steps = steps)
    }
    companion object {
        fun parse(json: String, venue: VenueMap): RouteGeometry {
            val root = JSONObject(json)
            require(root.getString("status") == "debug-draft" && root.getString("event") == venue.event)
            val array = root.getJSONArray("paths")
            val paths = (0 until array.length()).associate { i ->
                val entry = array.getJSONObject(i); val points = entry.getJSONArray("via")
                (entry.getString("from") to entry.getString("to")) to (0 until points.length()).map { n ->
                    val p = points.getJSONArray(n); PlanPoint(p.getDouble(0), p.getDouble(1)).also { require(venue.contains(it)) }
                }
            }
            val entries = root.optJSONObject("hallEntries")?.let { e -> e.keys().asSequence().associateWith { id ->
                val p = e.getJSONArray(id); PlanPoint(p.getDouble(0), p.getDouble(1)).also { require(venue.contains(it)) }
            } }.orEmpty()
            require(venue.tables.all { it.approachNodeId != null || it.routingArea in entries })
            val cells = root.optJSONObject("gridCellMetres")?.let { c -> c.keys().asSequence().associateWith { c.getDouble(it).also { v -> require(v in .2..1.0) } } }.orEmpty()
            return RouteGeometry(venue, paths, entries, cells, root.optJSONObject("outdoorWalk")?.let { OutdoorWalk(it, venue) })
        }
    }
}
