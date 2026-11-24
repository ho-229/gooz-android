package app.gooz.android.map.routing

import kotlin.math.*

internal data class AislePoint(val x: Double, val y: Double)

/** Checks whole segments against the actual polygons, including the table clearance. */
internal class IndoorWalkableArea(private val hall: List<AislePoint>, tables: List<List<AislePoint>>) {
    private class Obstacle(val polygon: List<AislePoint>) {
        val left = polygon.minOf { it.x } - CLEARANCE
        val right = polygon.maxOf { it.x } + CLEARANCE
        val bottom = polygon.minOf { it.y } - CLEARANCE
        val top = polygon.maxOf { it.y } + CLEARANCE
    }
    private val obstacles = tables.map(::Obstacle)
    // Nearby grid edges are checked repeatedly by routing; avoid scanning every table each time.
    private val buckets = buildMap<Pair<Int, Int>, MutableList<Int>> {
        obstacles.forEachIndexed { index, obstacle ->
            for (x in bucket(obstacle.left)..bucket(obstacle.right)) {
                for (y in bucket(obstacle.bottom)..bucket(obstacle.top)) getOrPut(x to y) { mutableListOf() }.add(index)
            }
        }
    }

    fun canWalk(a: AislePoint, b: AislePoint): Boolean {
        if (!inside(a, hall) || !inside(b, hall)) return false
        if (hall.indices.any { intersects(a, b, hall[it], hall[(it + 1) % hall.size]) }) return false
        val left = min(a.x, b.x); val right = max(a.x, b.x)
        val bottom = min(a.y, b.y); val top = max(a.y, b.y)
        val minX = bucket(left); val maxX = bucket(right)
        val minY = bucket(bottom); val maxY = bucket(top)
        // Most neighbour checks in the aisle grid stay inside a single bucket.
        val candidates = if (minX == maxX && minY == maxY) buckets[minX to minY].orEmpty()
        else buildSet {
            for (x in minX..maxX) for (y in minY..maxY) buckets[x to y]?.let(::addAll)
        }
        return candidates.none { index ->
            val obstacle = obstacles[index]
            if (right < obstacle.left || left > obstacle.right || top < obstacle.bottom || bottom > obstacle.top) false
            else {
                val polygon = obstacle.polygon
                inside(a, polygon) || inside(b, polygon) || polygon.indices.any { i ->
                    val c = polygon[i]; val d = polygon[(i + 1) % polygon.size]
                    intersects(a, b, c, d) || minOf(edgeDistance(a, c, d), edgeDistance(b, c, d),
                        edgeDistance(c, a, b), edgeDistance(d, a, b)) < CLEARANCE - 1e-8
                }
            }
        }
    }

    fun straighten(path: List<AislePoint>): List<AislePoint> {
        if (path.size < 3) return path
        val result = mutableListOf(path.first())
        var anchor = 0
        while (anchor < path.lastIndex) {
            // A later point can be visible even if an earlier one is behind a table corner.
            val next = (path.lastIndex downTo anchor + 1).first { canWalk(path[anchor], path[it]) }
            result += path[next]
            anchor = next
        }
        return result
    }

    companion object {
        const val CLEARANCE = .3
        private fun bucket(value: Double) = floor(value / 8.0).toInt()
        fun inside(p: AislePoint, polygon: List<AislePoint>): Boolean {
            var result = false
            polygon.indices.forEach { i ->
                val a = polygon[i]; val b = polygon[(i + 1) % polygon.size]
                if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) result = !result
            }
            return result
        }
        fun edgeDistance(p: AislePoint, a: AislePoint, b: AislePoint): Double {
            val dx = b.x - a.x; val dy = b.y - a.y
            val t = if (dx * dx + dy * dy == 0.0) 0.0 else (((p.x - a.x) * dx + (p.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            return hypot(p.x - a.x - dx * t, p.y - a.y - dy * t)
        }
        private fun intersects(a: AislePoint, b: AislePoint, c: AislePoint, d: AislePoint): Boolean {
            if (max(a.x, b.x) < min(c.x, d.x) || min(a.x, b.x) > max(c.x, d.x) ||
                max(a.y, b.y) < min(c.y, d.y) || min(a.y, b.y) > max(c.y, d.y)) return false
            fun cross(p: AislePoint, q: AislePoint, r: AislePoint) = (q.x - p.x) * (r.y - p.y) - (q.y - p.y) * (r.x - p.x)
            return cross(a, b, c) * cross(a, b, d) <= 0 && cross(c, d, a) * cross(c, d, b) <= 0
        }
    }
}
