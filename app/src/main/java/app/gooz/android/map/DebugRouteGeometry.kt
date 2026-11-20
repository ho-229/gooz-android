package app.gooz.android.map

import app.gooz.android.R
import app.gooz.android.i18n.*
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Explicitly draft geometry for position/navigation interaction tests, kept separate from map facts. */
class DebugRouteGeometry private constructor(private val venue: VenueMap, private val paths: Map<Pair<String, String>, List<PlanPoint>>,
    private val entries: Map<String, PlanPoint>, private val gridCells: Map<String, Double>) {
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
    private fun locationConnections(navigator: VenueNavigator, location: TourLocation, snapEntries: Boolean = true): List<Connection> {
        fun anchor(node: GuideNode) = if (snapEntries) node(node) else
            entries[node.placeId]?.let { node.copy(point = it) } ?: node
        val candidates = navigator.edges.filter { it.kind != GuideKind.OUTDOOR }.flatMap { edge ->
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
                if (closest == null) emptyList() else {
                    val (i, p) = closest
                    listOf(Connection(from, (points.take(i + 1) + p).reversed()), Connection(to, listOf(p) + points.drop(i + 1)))
                }
            }
        }.filter { connection -> venue.halls.none { it.id == connection.node.placeId && it.closed } }
        val distance = candidates.minOfOrNull { it.points.first().distanceTo(location.point) } ?: return emptyList()
        // Only join the nearest known corridor, never cut across a building to a different corridor.
        return candidates.filter { it.points.first().distanceTo(location.point) <= distance + .5 && distance <= 25 }
    }
    fun containsLocation(navigator: VenueNavigator, location: TourLocation) =
        // Containment must not build any routing grids on the UI thread. The 25 m corridor
        // tolerance is much larger than the sub-metre adjustment used for an entry's path.
        locationHall(location) != null || locationConnections(navigator, location, snapEntries = false).isNotEmpty()

    fun fromLocation(navigator: VenueNavigator, location: TourLocation, toId: String, day: Int): GuideRoute {
        val target = venue.byId.getValue(toId)
        requireUi(day in target.days) { UiText(R.string.text_is_closed_on_this_day, toId) }
        val hall = locationHall(location)
        if (hall != null) {
            val points = if (hall.id == target.routingArea && target.approachNodeId == null) pathfinder(hall.id).path(location.point, target)
                else pathfinder(hall.id).path(location.point, entry(hall.id))
            val origin = GuideNode("current-location", hall.id, UiText(R.string.text_current_location), location.level, points.first())
            if (hall.id == target.routingArea && target.approachNodeId == null) {
                val destination = GuideNode(toId, target.routingArea, UiText(target.label), target.level, points.last())
                return GuideRoute(origin, destination, listOf(GuideStep(origin, destination, GuideKind.BOOTH, UiText(R.string.text_follow_the_aisle_to, toId), points)), day)
            }
            val rest = between(navigator, navigator.targets(venue, hall.id).single { it.level == hall.level }.id, toId, day)
            return rest.copy(origin = origin, steps = listOf(GuideStep(origin, rest.origin, GuideKind.WALK, UiText(R.string.text_head_to_the_hall_connection), points)) + rest.steps)
        }
        return locationConnections(navigator, location).mapNotNull { connection -> runCatching {
            val rest = between(navigator, connection.node.id, toId, day)
            val origin = GuideNode("current-location", connection.node.placeId, UiText(R.string.text_current_location), location.level, connection.points.first())
            if (connection.points.size == 1) rest.copy(origin = origin)
            else rest.copy(origin = origin, steps = listOf(GuideStep(origin, rest.origin, GuideKind.WALK, UiText(R.string.text_continue_along_this_passage), connection.points)) + rest.steps)
        }.getOrNull() }.minByOrNull { TrackedRoute(it).length } ?: errorUi(UiText(R.string.text_no_connected_route_near_your_location))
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
            val approach = approach(fromTable)
            val origin = GuideNode(fromId, fromTable.routingArea, UiText(fromTable.label), fromTable.level, approach.last())
            if (fromTable.routingArea == toTable.routingArea && toTable.approachNodeId == null) {
                val points = pathfinder(requireNotNull(toTable.routingArea)).path(origin.point, toTable)
                val target = GuideNode(toId, toTable.routingArea, UiText(toTable.label), toTable.level, points.last())
                return GuideRoute(origin, target, listOf(GuideStep(origin, target, GuideKind.BOOTH, UiText(R.string.text_follow_the_aisle_to, toId), points)), day)
            }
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
                    ?: if (step.kind == GuideKind.FLOOR) listOf(from.point, to.point) else errorUi(UiText(R.string.text_this_simulation_route_section_is_not_available_yet))
                (listOf(from.point) + middle + to.point).fold(emptyList<PlanPoint>()) { acc, p -> if (acc.lastOrNull() == p) acc else acc + p }
            }
            step.copy(from = from, to = to, geometry = geometry)
        }
        return route.copy(origin = origin, destination = steps.lastOrNull()?.to ?: node(route.destination), steps = steps)
    }
    companion object {
        fun parse(json: String, venue: VenueMap): DebugRouteGeometry {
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
            return DebugRouteGeometry(venue, paths, entries, cells)
        }
    }
}
