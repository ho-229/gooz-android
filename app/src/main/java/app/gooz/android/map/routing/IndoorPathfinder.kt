package app.gooz.android.map.routing

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.PlanPoint
import app.gooz.android.map.VenueMap
import app.gooz.android.map.VenueTable
import app.gooz.android.map.routing.IndoorWalkableArea.Companion.edgeDistance
import app.gooz.android.map.routing.IndoorWalkableArea.Companion.inside
import java.util.PriorityQueue
import kotlin.math.*

/** Prototype aisle graph from the registered floor/table polygons; not surveyed routing data. */
internal class IndoorPathfinder(venue: VenueMap, hallId: String, private val cell: Double = .75) {
    init { require(cell in .2..1.0) }
    private val reference = venue.placesById.getValue(hallId).point
    private val scale = longitudeScale(reference.y)
    private val tables = venue.tables.filter { it.routingArea == hallId }
    // Use a regular island table, not a slanted wall booth. This works for every hall.
    private val axis = tables.groupBy { t ->
        val a = t.polygon[0]; val b = t.polygon[1]
        round(atan2((b.y - a.y) * 111320, (b.x - a.x) * scale) * 180 / PI).toInt()
    }.maxBy { it.value.size }.value.first().polygon.let {
        atan2((it[1].y - it[0].y) * 111320, (it[1].x - it[0].x) * scale)
    }
    private fun local(p: PlanPoint): AislePoint {
        val x = (p.x - reference.x) * scale; val y = (p.y - reference.y) * 111320
        return AislePoint(x * cos(axis) + y * sin(axis), -x * sin(axis) + y * cos(axis))
    }
    private fun world(p: AislePoint) = PlanPoint(reference.x + (p.x * cos(axis) - p.y * sin(axis)) / scale,
        reference.y + (p.x * sin(axis) + p.y * cos(axis)) / 111320)
    private val hall = venue.halls.single { it.id == hallId }.polygon.map(::local)
    private val obstacles = tables.map { it.polygon.map(::local) }
    private val walkable = IndoorWalkableArea(hall, obstacles)
    private val left = hall.minOf { it.x }; private val bottom = hall.minOf { it.y }
    private val width = ceil((hall.maxOf { it.x } - left) / cell).toInt() + 1
    private val height = ceil((hall.maxOf { it.y } - bottom) / cell).toInt() + 1
    private fun point(index: Int) = AislePoint(left + (index % width) * cell, bottom + (index / width) * cell)
    init { require(width > 0 && height > 0 && width.toLong() * height <= 2_000_000) }
    private val free = BooleanArray(width * height) { inside(point(it), hall) }.apply {
        obstacles.forEach { polygon ->
            val x1 = floor((polygon.minOf { it.x } - left - .3) / cell).toInt().coerceAtLeast(0)
            val x2 = ceil((polygon.maxOf { it.x } - left + .3) / cell).toInt().coerceAtMost(width - 1)
            val y1 = floor((polygon.minOf { it.y } - bottom - .3) / cell).toInt().coerceAtLeast(0)
            val y2 = ceil((polygon.maxOf { it.y } - bottom + .3) / cell).toInt().coerceAtMost(height - 1)
            for (y in y1..y2) for (x in x1..x2) {
                val index = y * width + x; val p = point(index)
                if (inside(p, polygon) || polygon.indices.any { edgeDistance(p, polygon[it], polygon[(it + 1) % polygon.size]) < .3 }) this[index] = false
            }
        }
    }
    private val directions = listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
    private val checkedEdges = IntArray(free.size)
    private val openEdges = IntArray(free.size)
    private fun canStep(from: Int, to: Int, direction: Int): Boolean {
        val mask = 1 shl direction
        if (checkedEdges[from] and mask == 0) {
            val reverse = 1 shl (direction xor 1)
            if (walkable.canWalk(point(from), point(to))) {
                openEdges[from] = openEdges[from] or mask
                openEdges[to] = openEdges[to] or reverse
            }
            checkedEdges[from] = checkedEdges[from] or mask
            checkedEdges[to] = checkedEdges[to] or reverse
        }
        return openEdges[from] and mask != 0
    }
    // Small pockets between tightly packed tables may be free but unreachable from the entrance.
    // Snapping a hall entrance needs the free cells, but does not traverse the aisle graph.
    private val components by lazy { connectedComponents() }
    private fun connectedComponents() = IntArray(free.size) { -1 }.apply {
        var label = 0
        val queue = ArrayDeque<Int>()
        for (seed in indices) if (free[seed] && this[seed] == -1) {
            this[seed] = label; queue.add(seed)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst(); val x = current % width; val y = current / width
                directions.forEachIndexed { direction, (dx, dy) ->
                    val nx = x + dx; val ny = y + dy
                    if (nx in 0 until width && ny in 0 until height) {
                        val next = ny * width + nx
                        if (free[next] && this[next] == -1 && canStep(current, next, direction)) { this[next] = label; queue.add(next) }
                    }
                }
            }
            label++
        }
    }
    private fun nearest(p: PlanPoint, component: Int? = null): Int {
        val target = local(p)
        val cx = ((target.x - left) / cell).roundToInt().coerceIn(0, width - 1)
        val cy = ((target.y - bottom) / cell).roundToInt().coerceIn(0, height - 1)
        var best = -1; var squared = Double.POSITIVE_INFINITY
        fun consider(x: Int, y: Int) {
            val index = y * width + x
            if (free[index] && (component == null || components[index] == component)) {
                val candidate = point(index)
                val distance = (candidate.x - target.x).pow(2) + (candidate.y - target.y).pow(2)
                if (distance < squared || (distance == squared && index < best)) { best = index; squared = distance }
            }
        }
        // Expanding grid rings avoid scanning the whole hall for every table.
        // Stop only when even the closest unvisited row/column is further away.
        for (radius in 0..max(width, height)) {
            val x1 = (cx - radius).coerceAtLeast(0); val x2 = (cx + radius).coerceAtMost(width - 1)
            val y1 = (cy - radius).coerceAtLeast(0); val y2 = (cy + radius).coerceAtMost(height - 1)
            for (x in x1..x2) { consider(x, y1); if (y2 != y1) consider(x, y2) }
            for (y in y1 + 1 until y2) { consider(x1, y); if (x2 != x1) consider(x2, y) }
            val outside = minOf(
                if (x1 > 0) abs(target.x - (left + (x1 - 1) * cell)) else Double.POSITIVE_INFINITY,
                if (x2 < width - 1) abs(target.x - (left + (x2 + 1) * cell)) else Double.POSITIVE_INFINITY,
                if (y1 > 0) abs(target.y - (bottom + (y1 - 1) * cell)) else Double.POSITIVE_INFINITY,
                if (y2 < height - 1) abs(target.y - (bottom + (y2 + 1) * cell)) else Double.POSITIVE_INFINITY)
            if (best >= 0 && squared < outside * outside) return best
        }
        check(best >= 0) { UiText(R.string.text_no_connected_walkable_area_in_this_hall) }
        return best
    }
    fun snap(p: PlanPoint) = world(point(nearest(p)))

    fun trailBetween(from: PlanPoint, to: PlanPoint): List<PlanPoint>? {
        if (walkable.canWalk(local(from), local(to))) return listOf(from, to)
        val aisle = try { path(from, to) } catch (_: app.gooz.android.i18n.UiException) { return null }
        if (!walkable.canWalk(local(from), local(aisle.first())) || !walkable.canWalk(local(aisle.last()), local(to))) return null
        return buildList {
            add(from)
            for (point in aisle) if (point != last()) add(point)
            if (last() != to) add(to)
        }
    }

    private fun tableCell(start: Int, table: VenueTable): Int {
        val goal = nearest(table.center, components[start])
        requireUi(world(point(goal)).distanceTo(table.center) < 4) { UiText(R.string.text_the_aisle_near_is_not_connected_yet, table.id) }
        return goal
    }

    fun tableApproach(from: PlanPoint, table: VenueTable) = world(point(tableCell(nearest(from), table)))

    @Synchronized
    fun path(from: PlanPoint, table: VenueTable): List<PlanPoint> {
        val start = nearest(from)
        return path(from, start, tableCell(start, table))
    }
    @Synchronized
    fun path(from: PlanPoint, to: PlanPoint): List<PlanPoint> {
        val start = nearest(from); val goal = nearest(to, components[start])
        requireUi(world(point(goal)).distanceTo(to) < 4) { UiText(R.string.text_your_location_is_not_connected_to_an_entrance_aisle) }
        return path(from, start, goal)
    }
    private fun path(from: PlanPoint, start: Int, goal: Int): List<PlanPoint> {
        val scores = DoubleArray(free.size) { Double.POSITIVE_INFINITY }
        val previous = IntArray(free.size) { -1 }
        data class Candidate(val id: Int, val score: Double)
        val queue = PriorityQueue<Candidate>(compareBy { it.score })
        fun heuristic(id: Int) = (abs(id % width - goal % width) + abs(id / width - goal / width)).toDouble()
        scores[start] = 0.0; queue.add(Candidate(start, heuristic(start)))
        val visited = BooleanArray(free.size)
        while (queue.isNotEmpty()) {
            val current = queue.remove().id
            if (visited[current]) continue
            visited[current] = true
            if (current == goal) break
            val x = current % width; val y = current / width
            directions.forEachIndexed { direction, (dx, dy) ->
                val nx = x + dx; val ny = y + dy
                if (nx in 0 until width && ny in 0 until height) {
                    val next = ny * width + nx
                    if (free[next] && scores[current] + 1 < scores[next] && canStep(current, next, direction)) {
                        scores[next] = scores[current] + 1; previous[next] = current
                        queue.add(Candidate(next, scores[next] + heuristic(next)))
                    }
                }
            }
        }
        requireUi(visited[goal]) { UiText(R.string.text_nearby_aisles_are_not_connected_yet) }
        val indices = mutableListOf(goal)
        while (indices.last() != start) indices += previous[indices.last()]
        val path = indices.reversed()
        // Remove grid stair-steps only when the complete shortcut has table clearance and stays in the hall.
        val simplified = path.filterIndexed { i, value -> i == 0 || i == path.lastIndex || value - path[i - 1] != path[i + 1] - value }
        return walkable.straighten(simplified.map(::point)).map(::world).let { if (it.size == 1) listOf(from, it.single()) else it }
    }
}
