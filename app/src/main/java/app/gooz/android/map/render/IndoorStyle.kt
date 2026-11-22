package app.gooz.android.map.render

import android.graphics.*
import app.gooz.android.map.IndoorCatalog
import app.gooz.android.map.routing.GuideKind
import app.gooz.android.map.routing.interpolate
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*
import org.maplibre.geojson.Point

/** Facility markers are approximate transfer areas, not asserted elevator/stair entrances. */
internal class IndoorStyle(private val catalog: IndoorCatalog, private val strings: app.gooz.android.i18n.Strings) {
    private var captionKeys = emptySet<String>()
    fun attach(style: Style) {
        style.addSource(GeoJsonSource("indoor-transfers", FeatureCollection.fromFeatures(emptyList())))
        style.addLayer(SymbolLayer("indoor-transfer-icons", "indoor-transfers").withFilter(neq(get("highlighted"), literal(true))).withProperties(
            iconImage(get("icon")), iconSize(interpolate(linear(), zoom(), stop(15, .7), stop(18, .85), stop(20, 1.0), stop(22, 1.15))),
            iconAllowOverlap(true), iconIgnorePlacement(false), iconOffset(arrayOf(0f, 0f))
        ).apply { minZoom = 15f })
        style.addLayer(SymbolLayer("indoor-transfer-next", "indoor-transfers").withFilter(eq(get("highlighted"), literal(true))).withProperties(
            iconImage(get("icon")), iconSize(interpolate(linear(), zoom(), stop(15, .8), stop(18, .95), stop(20, 1.1), stop(22, 1.25))),
            iconAllowOverlap(true), iconIgnorePlacement(false), iconOffset(arrayOf(0f, 0f))))
    }
    fun update(style: Style, level: String?, overlay: GuideOverlay?) {
        val route = overlay?.displayPath?.route ?: overlay?.route
        val floor = level ?: overlay?.progress?.level ?: route?.origin?.level
        val features = catalog.routeTransfers(route, floor).map { transfer ->
            val activeRoute = overlay?.route
            val next = overlay?.progress?.takeUnless { it.arrived }?.let { progress ->
                activeRoute?.steps?.drop(progress.step)?.firstOrNull { it.kind == GuideKind.FLOOR }
            }
            val leg = next?.takeIf { transfer.id in setOf(it.from.id, it.to.id) }
                ?: route?.steps?.firstOrNull { it.kind == GuideKind.FLOOR && transfer.id in setOf(it.from.id, it.to.id) }
            val highlighted = next != null && leg == next
            val direction = leg?.let { if (transfer.order(it.to.level) > transfer.order(it.from.level)) "up" else "down" } ?: transfer.direction
            val caption = leg?.let { "${it.from.level} → ${it.to.level}" } ?: strings.resolve(transfer.caption)
            val key = "transfer-badge-${transfer.id}-$direction-$caption"
            if (key !in captionKeys) { style.addImage(key, transferBadge(direction, caption)); captionKeys = captionKeys + key }
            Feature.fromGeometry(Point.fromLngLat(transfer.point.x, transfer.point.y)).apply {
                addStringProperty("id", transfer.id); addStringProperty("icon", key); addBooleanProperty("highlighted", highlighted)
            }
        }
        style.getSourceAs<GeoJsonSource>("indoor-transfers")?.setGeoJson(FeatureCollection.fromFeatures(features))
    }
}

private fun transferIcon(direction: String): Bitmap = mapBitmap(72, 72).apply {
    val canvas = Canvas(this)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    canvas.drawRoundRect(4f, 4f, 68f, 68f, 16f, 16f, paint)
    paint.color = Color.rgb(207, 82, 59); paint.style = Paint.Style.STROKE; paint.strokeWidth = 3f
    canvas.drawRoundRect(4f, 4f, 68f, 68f, 16f, 16f, paint)
    paint.strokeWidth = 4f; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
    // Stairs silhouette plus a diagonal direction arrow; the center stays on the transfer.
    canvas.drawPath(Path().apply {
        moveTo(15f, 55f); lineTo(28f, 55f); lineTo(28f, 43f); lineTo(40f, 43f)
        lineTo(40f, 31f); lineTo(54f, 31f); lineTo(54f, 18f)
    }, paint)
    if (direction == "down") {
        canvas.drawLine(40f, 17f, 17f, 40f, paint)
        canvas.drawLine(17f, 40f, 17f, 29f, paint); canvas.drawLine(17f, 40f, 28f, 40f, paint)
    } else {
        canvas.drawLine(17f, 40f, 40f, 17f, paint)
        canvas.drawLine(40f, 17f, 29f, 17f, paint); canvas.drawLine(40f, 17f, 40f, 28f, paint)
    }
}

/** One sprite keeps the floor caption attached while zooming; stairs center is the anchor. */
private fun transferBadge(direction: String, caption: String): Bitmap {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
    val width = maxOf(104, kotlin.math.ceil(paint.measureText(caption) + 20).toInt())
    return mapBitmap(width, 128).apply {
        val canvas = Canvas(this)
        canvas.drawBitmap(transferIcon(direction), (width - 72) / 2f, 28f, null)
        paint.color = Color.WHITE; paint.style = Paint.Style.STROKE; paint.strokeWidth = 5f
        canvas.drawText(caption, width / 2f, 120f, paint)
        paint.color = Color.rgb(42,42,40); paint.style = Paint.Style.FILL
        canvas.drawText(caption, width / 2f, 120f, paint)
    }
}
