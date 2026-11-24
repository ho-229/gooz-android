package app.gooz.android.map.routing

import app.gooz.android.R
import app.gooz.android.data.dataJson
import app.gooz.android.i18n.*
import app.gooz.android.map.PlanPoint
import app.gooz.android.map.VenueMap
import app.gooz.android.map.VenueTable
import kotlinx.serialization.Contextual
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.json.JSONObject

enum class GuideStage { BROWSE, ORIGIN, PREVIEW, GUIDING, ARRIVED }
enum class GuideKind(val label: UiText) { WALK(UiText(R.string.text_indoor_walk)), OUTDOOR(UiText(R.string.text_outdoor_walk)), CONNECTION(UiText(R.string.text_hall_connection)), FLOOR(UiText(R.string.text_floor_change_220)), BOOTH(UiText(R.string.text_find_table)) }
@Serializable
data class GuideNode(val id: String, val placeId: String?, @Contextual val name: UiText, val level: String, val point: PlanPoint, val destination: Boolean = true, val signs: List<String> = emptyList()) {
    val caption get() = UiText(R.string.text_name_and_level, name, level)
}
data class GuideEdge(val from: String, val to: String, val kind: GuideKind, val forward: String, val reverse: String, val geometry: List<PlanPoint>, val beforeAdmission: Boolean = false)
@Serializable
data class GuideStep(val from: GuideNode, val to: GuideNode, val kind: GuideKind, @Contextual val instruction: UiText, val geometry: List<PlanPoint> = emptyList()) {
    val title get() = if (kind == GuideKind.FLOOR) UiText(R.string.text_go_to_222, to.level, to.name) else UiText(R.string.text_to_223, to.name)
}
@Serializable
data class GuideRoute(val origin: GuideNode, val destination: GuideNode, val steps: List<GuideStep>, val day: Int) {
    val floorChanges get() = steps.count { it.kind == GuideKind.FLOOR }
}
data class GuidePlan(val route: GuideRoute? = null, val error: UiText? = null)

/** Saved route selection; location-derived progress is stored separately in NavigationState. */
@Serializable
data class GuideSession(
    val stage: GuideStage = GuideStage.BROWSE, @SerialName("destination") val destinationId: String = "", @SerialName("node") val destinationNodeId: String = "",
    @SerialName("origin") val originId: String = "", val day: Int = 1, val currentOrigin: TourLocation? = null,
) {
    fun begin(destination: String, day: Int, singleNode: String?) = GuideSession(GuideStage.ORIGIN, destination, singleNode.orEmpty(), day = day)
    fun chooseOrigin(id: String) = copy(originId = id, currentOrigin = null)
    fun preview(plan: GuidePlan) = if (stage == GuideStage.ORIGIN && plan.route != null) copy(stage = GuideStage.PREVIEW) else this
    fun start(plan: GuidePlan) = if (stage == GuideStage.PREVIEW && plan.route != null) copy(stage = GuideStage.GUIDING) else this
    fun encode(): String = dataJson.encodeToString(this)
    companion object {
        fun decode(value: String): GuideSession = runCatching {
            dataJson.decodeFromString<GuideSession>(value).also { require(it.day in 1..7) }
        }.getOrDefault(GuideSession())
    }
}

/** Selects connected venue legs. Geometry and location tracking are supplied by separate components. */
class VenueNavigator(val nodes: List<GuideNode>, val edges: List<GuideEdge>) {
    val byId = nodes.associateBy { it.id }
    val publicNodes = edges.filter { it.beforeAdmission }.flatMap { listOf(it.from, it.to) }.toSet()
    fun targets(venue: VenueMap, destination: String): List<GuideNode> {
        val table = venue.byId[destination]
        table?.approachNodeId?.let { return listOfNotNull(byId[it]) }
        return nodes.filter { it.destination && it.placeId == (table?.routingArea ?: destination) && (table == null || it.level == table.level) }
    }
    fun plan(venue: VenueMap, session: GuideSession): GuidePlan {
        if (session.day !in venue.days) return GuidePlan(error = UiText(R.string.text_choose_an_event_day_first))
        val table = venue.byId[session.destinationId]
        if (table != null && session.day !in table.days) return GuidePlan(error = UiText(R.string.text_this_booth_is_closed_on_day, session.day))
        if (venue.halls.any { it.id == session.destinationId && it.closed }) return GuidePlan(error = UiText(R.string.text_this_hall_is_closed_during, venue.event))
        val target = targets(venue, session.destinationId).find { it.id == session.destinationNodeId }
            ?: return GuidePlan(error = UiText(R.string.text_choose_the_destination_floor))
        val origin = byId[session.originId] ?: return GuidePlan(error = UiText(R.string.pos_origin))
        return path(venue, origin, target, session.day, table)
    }

    internal fun path(venue: VenueMap, origin: GuideNode, target: GuideNode, day: Int, table: VenueTable? = null, publicOnly: Boolean = false): GuidePlan {
        val blocked = venue.halls.filter { it.closed }.map { it.id }.toSet()
        if (origin.placeId in blocked || target.placeId in blocked) return GuidePlan(error = UiText(R.string.text_this_location_is_closed_during, venue.event))
        val previous = mutableMapOf<String, Pair<String, GuideEdge>>()
        val visited = mutableSetOf(origin.id)
        val queue = ArrayDeque<String>().apply { add(origin.id) }
        while (queue.isNotEmpty() && target.id !in visited) {
            val current = queue.removeFirst()
            edges.filter { (!publicOnly || it.beforeAdmission) && (it.from == current || it.to == current) }.forEach { edge ->
                val next = if (edge.from == current) edge.to else edge.from
                if (byId.getValue(next).placeId !in blocked && visited.add(next)) {
                    previous[next] = current to edge; queue.add(next)
                }
            }
        }
        if (target.id !in visited) return GuidePlan(error = UiText(R.string.text_no_route_is_available_between_these_locations_follow_on_site_sign))
        val reversed = mutableListOf<GuideStep>()
        var cursor = target.id
        while (cursor != origin.id) {
            val (before, edge) = previous.getValue(cursor)
            val forward = edge.from == before
            reversed += GuideStep(byId.getValue(before), byId.getValue(cursor), edge.kind,
                UiText(if (edge.kind == GuideKind.FLOOR) R.string.route_change_floor else R.string.route_follow_signs, byId.getValue(cursor).name, byId.getValue(cursor).level), if (forward) edge.geometry else edge.geometry.reversed())
            cursor = before
        }
        val steps = reversed.reversed().toMutableList()
        val destination = if (table != null) GuideNode(table.id, table.routingArea, UiText(table.label), table.level, if (table.approachNodeId != null) target.point else table.center) else target
        if (table != null) steps += GuideStep(target, destination, GuideKind.BOOTH,
            UiText(R.string.text_follow_the_aisle_to, table.label))
        return GuidePlan(GuideRoute(origin, destination, steps, day))
    }

    companion object {
        fun parse(json: String, venue: VenueMap): VenueNavigator {
            val root = JSONObject(json)
            require(root.getInt("schemaVersion") == 1 && root.getString("event") == venue.event)
            require(root.getString("mode") == "landmark-wayfinding")
            fun connection(id: String) = venue.connections.single { it.id == id }
            val nodeArray = root.getJSONArray("nodes")
            val nodes = (0 until nodeArray.length()).map { index ->
                val n = nodeArray.getJSONObject(index)
                val place = n.optString("place").takeIf(String::isNotEmpty)
                val anchor = n.optJSONObject("anchor")
                val explicit = n.optJSONArray("point")
                val point = if (explicit != null) PlanPoint(explicit.getDouble(0), explicit.getDouble(1))
                    else if (anchor != null) connection(anchor.getString("connection")).points[anchor.getInt("index")]
                    else venue.placesById.getValue(requireNotNull(place)).point
                GuideNode(n.getString("id"), place, UiText(n.getString("name")), navigationLevel(n.getString("level")), point, n.optBoolean("destination", true),
                    n.optJSONArray("signs")?.let { list -> List(list.length()) { list.getString(it) } }.orEmpty())
            }
            val byId = nodes.associateBy { it.id }
            require(byId.size == nodes.size && nodes.all { venue.contains(it.point) })
            val edgeArray = root.getJSONArray("edges")
            val edges = (0 until edgeArray.length()).map { index ->
                val e = edgeArray.getJSONObject(index)
                val from = byId.getValue(e.getString("from")); val to = byId.getValue(e.getString("to"))
                val trace = e.optJSONObject("trace")
                val geometry = if (trace == null) emptyList() else {
                    val indices = trace.getJSONArray("indices"); val points = connection(trace.getString("connection")).points
                    (listOf(from.point) + (0 until indices.length()).map { points[indices.getInt(it)] } + to.point)
                        .fold(emptyList<PlanPoint>()) { acc, point -> if (acc.lastOrNull() == point) acc else acc + point }
                }
                GuideEdge(from.id, to.id, GuideKind.valueOf(e.getString("kind").uppercase()), e.getString("forward"), e.getString("reverse"), geometry, e.optBoolean("beforeAdmission"))
            }
            require(edges.all { it.from != it.to && it.forward.isNotBlank() && it.reverse.isNotBlank() })
            return VenueNavigator(nodes, edges)
        }
    }
}

private fun navigationLevel(level: String) = when (level) { "站外地面" -> "1F"; "站外平台" -> "2F"; else -> level }
