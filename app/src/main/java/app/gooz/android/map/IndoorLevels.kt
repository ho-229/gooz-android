package app.gooz.android.map

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.routing.*
import org.json.JSONObject

data class IndoorLevel(val id: String, val label: String)
data class IndoorBuilding(val id: String, val name: String, val hall: String, val places: Set<String>,
    val levels: List<IndoorLevel>, val polygon: List<PlanPoint>, val anchors: List<PlanPoint>)
data class FloorTransfer(val id: String, val point: PlanPoint, val level: String, val targets: List<String>, val name: UiText, val levelOrder: List<String> = emptyList()) {
    internal fun order(id: String) = levelOrder.indexOf(id).takeIf { it >= 0 } ?: levelNumber(id)
    val direction get() = when {
        targets.all { order(it) > order(level) } -> "up"
        targets.all { order(it) < order(level) } -> "down"
        else -> "both"
    }
    val caption get() = UiText(R.string.text_label_59, if (direction == "up") UiText(R.string.text_up_to) else if (direction == "down") UiText(R.string.text_down_to) else UiText(R.string.text_to_305), targets.joinToString(" / "))
}
internal fun levelNumber(level: String) = level.removeSuffix("F").toIntOrNull() ?: 0

class IndoorCatalog(val buildings: List<IndoorBuilding>, val transfers: List<FloorTransfer>) {
    fun routeTransfers(route: GuideRoute?, level: String?): List<FloorTransfer> {
        val changes = route?.steps?.filter { it.kind == GuideKind.FLOOR }.orEmpty()
        return transfers.filter { it.level == (level ?: route?.origin?.level) }.mapNotNull { transfer ->
            val targets = changes.mapNotNull { step ->
                when (transfer.id) {
                    step.from.id -> step.to.level
                    step.to.id -> step.from.level
                    else -> null
                }
            }.distinct().sortedBy(::levelNumber)
            if (targets.isEmpty()) null else transfer.copy(targets = targets)
        }
    }
    fun focused(point: PlanPoint?, zoom: Double): IndoorBuilding? {
        if (point == null || zoom < 17.0) return null
        return buildings.firstOrNull { contains(point, it.polygon) }
            ?: buildings.minByOrNull { building -> building.anchors.minOf { it.distanceTo(point) } }
                ?.takeIf { building -> building.anchors.any { it.distanceTo(point) < 55 } }
    }
    fun level(building: IndoorBuilding?, manualBuilding: String?, manualLevel: String?, positionLevel: String?): String? {
        if (building == null) return null
        val ids = building.levels.map { it.id }
        return manualLevel?.takeIf { manualBuilding == building.id && it in ids }
            ?: positionLevel?.takeIf { it in ids } ?: ids.first()
    }
    companion object {
        val EMPTY = IndoorCatalog(emptyList(), emptyList())
        fun parse(json: String, venue: VenueMap, navigator: VenueNavigator): IndoorCatalog {
            val root = JSONObject(json)
            require(root.getInt("schemaVersion") == 1 && root.getString("event") == venue.event)
            require(root.getString("transferAccuracy") == "approximate-landmark")
            val array = root.getJSONArray("buildings")
            val buildings = (0 until array.length()).map { i ->
                val item = array.getJSONObject(i); val ids = item.getJSONArray("places"); val levels = item.getJSONArray("levels")
                val places = (0 until ids.length()).map(ids::getString).toSet()
                IndoorBuilding(item.getString("id"), item.getString("name"), item.getString("hall"), places,
                    (0 until levels.length()).map { j -> levels.getJSONObject(j).let { IndoorLevel(it.getString("id"), it.getString("label")) } },
                    venue.halls.single { it.id == item.getString("hall") }.polygon,
                    navigator.nodes.filter { it.placeId in places }.map { it.point }.distinct())
                    .also { require(it.levels.size > 1 && it.levels.map { l -> l.id }.distinct().size == it.levels.size && it.anchors.isNotEmpty()) }
            }
            val transfers = navigator.nodes.mapNotNull { node ->
                val targets = navigator.edges.filter { it.kind == GuideKind.FLOOR && (it.from == node.id || it.to == node.id) }
                    .map { navigator.byId.getValue(if (it.from == node.id) it.to else it.from).level }.distinct().sortedBy(::levelNumber)
                if (targets.isEmpty()) null else FloorTransfer(node.id, node.point, node.level, targets, node.name,
                    buildings.firstOrNull { node.placeId in it.places }?.levels.orEmpty().map { it.id })
            }
            return IndoorCatalog(buildings, transfers)
        }
        private fun contains(point: PlanPoint, polygon: List<PlanPoint>): Boolean {
            var result = false
            polygon.indices.forEach { i ->
                val a = polygon[i]; val b = polygon[(i + 1) % polygon.size]
                if ((a.y > point.y) != (b.y > point.y) && point.x < (b.x - a.x) * (point.y - a.y) / (b.y - a.y) + a.x) result = !result
            }
            return result
        }
    }
}
