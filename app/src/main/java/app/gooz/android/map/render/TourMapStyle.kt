package app.gooz.android.map.render

import android.graphics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    private val images = mutableSetOf<String>()
    fun attach(style: Style) {
        style.addSource(GeoJsonSource("tour-stops", FeatureCollection.fromFeatures(emptyList())))
        style.addLayer(SymbolLayer("tour-stop-markers", "tour-stops").withProperties(iconImage(get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true), iconSize(1.1f)))
    }
    suspend fun update(style: Style, stops: List<TourStop>, level: String?) {
        val registered = images.toSet()
        val sprites = HashMap<String, Bitmap>()
        val features = withContext(Dispatchers.Default) {
            stops.mapIndexedNotNull { index, stop ->
                val table = venue.byId[stop.tableId] ?: return@mapIndexedNotNull null
                if (level != null && table.level != level) return@mapIndexedNotNull null
                val key = if (stop.status == VisitStatus.VISITED) "tour-visited" else "tour-${index + 1}-${stop.priority}"
                if (key !in registered) sprites.getOrPut(key) { badge(index, stop) }
                Feature.fromGeometry(Point.fromLngLat(table.center.x, table.center.y)).apply {
                    addStringProperty("id", table.id)
                    addStringProperty("icon", key)
                }
            }
        }
        if (sprites.isNotEmpty()) {
            style.addImages(sprites)
            images.addAll(sprites.keys)
        }
        style.getSourceAs<GeoJsonSource>("tour-stops")?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun badge(index: Int, stop: TourStop): Bitmap {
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
        return bitmap
    }
}
