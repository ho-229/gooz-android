package app.gooz.android.map.render

import android.graphics.*
import androidx.compose.ui.graphics.toArgb
import app.gooz.android.data.TourStop
import app.gooz.android.data.VisitStatus
import app.gooz.android.map.VenueMap
import app.gooz.android.ui.color
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*
import org.maplibre.geojson.Point

internal class TourMapStyle(private val venue: VenueMap) {
    private var images = emptySet<String>()
    fun attach(style: Style) {
        style.addSource(GeoJsonSource("tour-stops", FeatureCollection.fromFeatures(emptyList())))
        style.addLayer(SymbolLayer("tour-stop-markers", "tour-stops").withProperties(iconImage(get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true), iconSize(1.1f)))
    }
    fun update(style: Style, stops: List<TourStop>, level: String?) {
        val features = stops.mapIndexedNotNull { index, stop ->
            val table = venue.byId[stop.tableId] ?: return@mapIndexedNotNull null
            if (level != null && table.level != level) return@mapIndexedNotNull null
            val key = "tour-${index + 1}-${stop.status}-${stop.priority}"
            if (key !in images) {
                val bitmap = mapBitmap(56, 56)
                val canvas = Canvas(bitmap)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                canvas.drawCircle(28f, 28f, 27f, paint)
                paint.color = if (stop.status == VisitStatus.PENDING) stop.priority.color.toArgb() else Color.DKGRAY
                canvas.drawCircle(28f, 28f, 23f, paint)
                paint.color = Color.WHITE; paint.textSize = if (index > 98) 19f else 24f; paint.textAlign = Paint.Align.CENTER; paint.isFakeBoldText = true
                if (stop.status == VisitStatus.VISITED) {
                    paint.style = Paint.Style.STROKE; paint.strokeWidth = 4f; paint.strokeCap = Paint.Cap.ROUND; paint.strokeJoin = Paint.Join.ROUND
                    canvas.drawPath(Path().apply { moveTo(17f, 28f); lineTo(25f, 36f); lineTo(40f, 20f) }, paint)
                } else canvas.drawText("${index + 1}", 28f, 28f - (paint.ascent() + paint.descent()) / 2, paint)
                style.addImage(key, bitmap); images = images + key
            }
            val point = table.center
            Feature.fromGeometry(Point.fromLngLat(point.x, point.y)).apply { addStringProperty("id", table.id); addStringProperty("icon", key) }
        }
        style.getSourceAs<GeoJsonSource>("tour-stops")?.setGeoJson(FeatureCollection.fromFeatures(features))
    }
}
