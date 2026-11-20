package app.gooz.android.map

import androidx.compose.runtime.staticCompositionLocalOf
import app.gooz.android.data.dataJson
import kotlinx.serialization.Serializable

@Serializable
data class TourLocation(val point: PlanPoint, val level: String) {
    fun encode() = dataJson.encodeToString(this)
    companion object {
        fun decode(value: String): TourLocation? = runCatching { dataJson.decodeFromString<TourLocation>(value) }.getOrNull()
    }
}

/** A location provider seam; the debug app retains the last simulated fix, never the map camera. */
internal val LocalTourLocation = staticCompositionLocalOf<TourLocation?> { null }

internal fun PlanPoint.insidePolygon(polygon: List<PlanPoint>) = IndoorWalkableArea.inside(
    AislePoint(x, y), polygon.map { AislePoint(it.x, it.y) })

internal fun PlanPoint.projectOn(a: PlanPoint, b: PlanPoint): PlanPoint {
    val scale = longitudeScale(a.y)
    val dx = (b.x - a.x) * scale; val dy = (b.y - a.y) * 111320
    val px = (x - a.x) * scale; val py = (y - a.y) * 111320
    return a.interpolate(b, if (dx * dx + dy * dy < .001) 0.0 else ((px * dx + py * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0))
}
