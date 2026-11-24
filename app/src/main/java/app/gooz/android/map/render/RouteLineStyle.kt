package app.gooz.android.map.render

import org.maplibre.android.maps.Style
import app.gooz.android.map.routing.RouteStroke
import app.gooz.android.map.routing.interpolate
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Native gradients on continuous polylines; floor gaps remain separate geometries. */
internal object RouteLineStyle {
    private fun layer(index: Int) = if (index == 0) "guide-lines" else "guide-lines-$index"
    private fun source(index: Int) = "guide-gradient-$index"
    private val empty get() = FeatureCollection.fromFeatures(emptyList())

    fun attach(style: Style) = ensure(style, 0)

    private fun ensure(style: Style, index: Int) {
        if (style.getLayer(layer(index)) != null) return
        style.addSource(GeoJsonSource(source(index), empty,
            GeoJsonOptions().withLineMetrics(true).withTolerance(0f).withMaxZoom(22)))
        val line = LineLayer(layer(index), source(index)).withProperties(
            lineWidth(6f), lineOffset(-3f), lineJoin(Property.LINE_JOIN_ROUND), lineCap(Property.LINE_CAP_ROUND))
        if (index == 0) style.addLayer(line) else style.addLayerBelow(line, layer(index - 1))
    }

    fun feature(stroke: RouteStroke, currentLevel: String?): Feature = Feature.fromGeometry(
        // Draw the near traversal last at crossings. Negate the offset to keep the same side.
        LineString.fromLngLats(stroke.points.asReversed().map { Point.fromLngLat(it.x, it.y) })
    ).apply {
        addBooleanProperty("active", stroke.active)
        addBooleanProperty("sameFloor", currentLevel == null || currentLevel == stroke.level)
        addNumberProperty("progress", stroke.progress)
        addNumberProperty("endProgress", stroke.endProgress)
    }

    fun update(style: Style, strokes: List<RouteStroke>, features: List<Feature>, currentLevel: String?) {
        var count = 0
        strokes.forEachIndexed { featureIndex, stroke ->
            if (!stroke.active) return@forEachIndexed
            val index = count++
            ensure(style, index)
            style.getSourceAs<GeoJsonSource>(source(index))!!.setGeoJson(features[featureIndex])
            val progress = subtract(literal(stroke.endProgress), product(lineProgress(), literal(stroke.endProgress - stroke.progress)))
            style.getLayerAs<LineLayer>(layer(index))!!.setProperties(
                lineGradient(interpolate(linear(), progress,
                    stop(0, rgba(100, 19, 46, 1)), stop(.35, rgba(184, 41, 61, 1)),
                    stop(.7, rgba(228, 92, 49, 1)), stop(1, rgba(214, 155, 22, 1)))),
                lineOpacity(if (currentLevel == null || currentLevel == stroke.level) 1f else .65f))
        }
        if (count == 0) style.getSourceAs<GeoJsonSource>(source(0))!!.setGeoJson(empty)
        var unused = count.coerceAtLeast(1)
        while (style.getLayer(layer(unused)) != null) {
            style.removeLayer(layer(unused))
            style.removeSource(source(unused))
            unused++
        }
    }
}
