package app.gooz.android.map.position

import kotlin.math.*

internal fun normalizeHeading(degrees: Double) = ((degrees % 360) + 360) % 360
internal fun smoothHeading(previous: Double?, next: Double, elapsedSeconds: Double): Double {
    if (previous == null) return normalizeHeading(next)
    val delta = ((next - previous + 540) % 360) - 180
    return normalizeHeading(previous + delta * (1 - exp(-elapsedSeconds.coerceAtLeast(0.0) / .18)))
}

/** Top of the current screen projected on the ground; upright devices use the outward screen normal. */
internal fun headingFromScreenMatrix(matrix: FloatArray): Double? {
    var east = matrix[1].toDouble(); var north = matrix[4].toDouble()
    if (hypot(east, north) < .25) { east = -matrix[2].toDouble(); north = -matrix[5].toDouble() }
    return if (hypot(east, north) < .1 || !east.isFinite() || !north.isFinite()) null
        else normalizeHeading(Math.toDegrees(atan2(east, north)))
}
