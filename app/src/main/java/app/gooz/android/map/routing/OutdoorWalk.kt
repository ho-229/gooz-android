package app.gooz.android.map.routing

import app.gooz.android.map.PlanPoint
import app.gooz.android.map.VenueMap
import org.json.JSONObject

/** Offline walking network. Junctions are shared map nodes, including at crossings. */
internal class OutdoorWalk(json: JSONObject, private val venue: VenueMap) {
    private val siteOutlines = json.optJSONArray("siteOutlines")?.let { rings ->
        List(rings.length()) { i -> rings.getJSONArray(i).let { points ->
            List(points.length()) { j -> points.getJSONArray(j).let { PlanPoint(it.getDouble(0), it.getDouble(1)) } }
        } }
    }.orEmpty()
    fun withinSite(point: PlanPoint) = siteOutlines.isEmpty() || siteOutlines.any { point.insidePolygon(it) }

    val level = json.getString("level")
    private val points = json.getJSONArray("points").let { rows ->
        require(rows.length() in 1..50_000)
        List(rows.length()) { i -> rows.getJSONArray(i).let { PlanPoint(it.getDouble(0), it.getDouble(1)) }.also { require(venue.contains(it)) } }
    }
    private val edges = json.getJSONArray("edges").let { rows ->
        require(rows.length() in 1..100_000)
        List(rows.length()) { i -> rows.getJSONArray(i).let { it.getInt(0) to it.getInt(1) }.also { (a,b) ->
            require(a in points.indices && b in points.indices && a != b)
        } }
    }
    private class Gate(val node: String, val next: IntArray, val distances: DoubleArray)
    private val gates = json.getJSONObject("gates").let { rows ->
        val connections = edges.toHashSet()
        require(rows.length() in 1..32)
        rows.keys().asSequence().associateWith { key ->
            val gate = rows.getJSONObject(key)
            val root = gate.getInt("root")
            val next = gate.getJSONArray("next").let { require(it.length() == points.size); IntArray(points.size, it::getInt) }
            require(root in points.indices && next[root] == root)
            val distances = DoubleArray(next.size) { Double.NaN }.apply { this[root] = 0.0 }
            for (start in next.indices) {
                if (next[start] == -1 || distances[start].isFinite()) continue
                var i = start
                val path = mutableListOf<Int>()
                while (distances[i].isNaN()) {
                    val j = next[i]
                    require(j in points.indices && ((i to j) in connections || (j to i) in connections))
                    distances[i] = Double.POSITIVE_INFINITY
                    path += i
                    i = j
                }
                require(distances[i].isFinite()) // Reject cycles before the map is used.
                for (node in path.asReversed()) distances[node] = distances[next[node]] + points[node].distanceTo(points[next[node]])
            }
            Gate(gate.getString("node"), next, distances)
        }
    }

    val connectors get() = gates.values.map { it.node }.distinct()

    data class Join(val a: Int, val b: Int, val point: PlanPoint)
    data class Approach(val gateId: String, val nodeId: String, val path: List<PlanPoint>)
    fun join(location: TourLocation, allowedGates: Set<String>? = null, maxDistance: Double = Double.POSITIVE_INFINITY): Join? {
        if (location.level != level || !venue.contains(location.point)) return null
        val reachable = gates.filterKeys { allowedGates == null || it in allowedGates }.values
        var distance = maxDistance
        var nearest: Join? = null
        val here = location.point
        val metresPerDegree = longitudeScale(here.y)
        for ((a,b) in edges) {
            val dx = distance / metresPerDegree
            val dy = distance / 111320.0
            val p = points[a]; val q = points[b]
            if (here.x < minOf(p.x,q.x) - dx || here.x > maxOf(p.x,q.x) + dx ||
                here.y < minOf(p.y,q.y) - dy || here.y > maxOf(p.y,q.y) + dy) continue
            val projection = here.projectOn(p,q)
            val gap = projection.distanceTo(here)
            if (gap < distance && reachable.any { it.distances[a].isFinite() || it.distances[b].isFinite() }) {
                nearest = Join(a,b,projection)
                distance = gap
            }
        }
        return nearest
    }

    fun approaches(join: Join, gateId: String?): List<Approach> = gates.mapNotNull { (id, gate) ->
        if (gateId != null && id != gateId) return@mapNotNull null
        val start = listOf(join.a, join.b).filter { gate.distances[it].isFinite() }
            .minByOrNull { join.point.distanceTo(points[it]) + gate.distances[it] } ?: return@mapNotNull null
        val path = buildList {
            add(join.point)
            var i = start
            while (true) {
                if (last() != points[i]) add(points[i])
                if (gate.next[i] == i) break
                i = gate.next[i]
            }
        }
        Approach(id, gate.node, path)
    }

    fun validate(navigator: VenueNavigator) = require(gates.all { (id, gate) ->
        id in navigator.byId && navigator.byId[gate.node]?.level == level
    })
}
