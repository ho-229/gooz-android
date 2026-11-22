package app.gooz.android.map.position

import app.gooz.android.map.PlanPoint
import app.gooz.android.map.routing.distanceTo
import app.gooz.android.map.routing.longitudeScale
import kotlin.math.*

/** Align horizontal ARCore metres (X, Z) to two positions on one mapped floor. */
internal class LandmarkAlignment private constructor(
    private val origin: PlanPoint, private val x: Double, private val z: Double,
    private val angle: Double
) {
    fun project(px: Double, pz: Double): PlanPoint {
        val dx = px - x
        val dz = pz - z
        val east = dx * cos(angle) + dz * sin(angle)
        val north = dx * sin(angle) - dz * cos(angle)
        return PlanPoint(origin.x + east / longitudeScale(origin.y), origin.y + north / 111320.0)
    }

    fun local(point: PlanPoint): Pair<Float, Float> {
        val east = (point.x - origin.x) * longitudeScale(origin.y)
        val north = (point.y - origin.y) * 111320.0
        return (x + east * cos(angle) + north * sin(angle)).toFloat() to
            (z + east * sin(angle) - north * cos(angle)).toFloat()
    }

    companion object {
        /** Match the horizontal bearing of the same screen axis in AR and true-north coordinates. */
        fun withHeading(origin: PlanPoint, x: Double, z: Double, dx: Double, dz: Double, bearing: Double): LandmarkAlignment? {
            if (hypot(dx, dz) < .1 || !bearing.isFinite()) return null
            return LandmarkAlignment(origin, x, z, atan2(dx, -dz) - Math.toRadians(bearing))
        }

        fun from(a: PlanPoint, b: PlanPoint, ax: Double, az: Double, bx: Double, bz: Double): LandmarkAlignment? {
            val walked = hypot(bx - ax, bz - az)
            val mapped = a.distanceTo(b)
            if (mapped !in 4.0..80.0 || !walked.isFinite() || abs(walked - mapped) > max(1.2, mapped * .2)) return null
            val east = (b.x - a.x) * longitudeScale(a.y)
            val north = (b.y - a.y) * 111320.0
            return LandmarkAlignment(a, ax, az, atan2(north, east) - atan2(az - bz, bx - ax))
        }
    }
}
