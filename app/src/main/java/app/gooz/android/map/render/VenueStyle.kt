package app.gooz.android.map.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import app.gooz.android.data.TourStop
import app.gooz.android.map.*
import app.gooz.android.map.position.DeviceHeading
import app.gooz.android.map.routing.NavigationFix
import app.gooz.android.map.routing.interpolate
import kotlin.math.ceil
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*

/** WGS84 longitude/latitude. Indoor registration is approximate, not surveyed. */
internal fun PlanPoint.latLng() = LatLng(y, x)
private fun PlanPoint.geoPoint() = Point.fromLngLat(x, y)
private fun polygon(points: List<PlanPoint>) = Polygon.fromLngLats(listOf(
    (if (points.last() == points.first()) points else points + points.first()).map { it.geoPoint() }))
private fun collection(features: List<Feature>) = FeatureCollection.fromFeatures(features)
private fun VenueTable.feature() = Feature.fromGeometry(polygon(polygon)).apply { addStringProperty("id", id) }
// Indoor tables are metre-sized. Preserve vertices through the full camera zoom
// range instead of magnifying simplified low-zoom vector tiles.
private fun geometryOptions() = GeoJsonOptions().withTolerance(0f).withMaxZoom(22)

internal class VenueStyle(private val venue: VenueMap, private val indoor: IndoorCatalog, private val strings: app.gooz.android.i18n.Strings) {
    private var style: Style? = null
    private val indoorStyle = IndoorStyle(indoor, strings)
    private val avatarStyle = FollowedAvatarStyle()
    private val tourStyle = TourMapStyle(venue)
    fun attach(target: Style) {
        style = target
        target.addSource(GeoJsonSource("halls", collection(venue.halls.map { hall ->
            Feature.fromGeometry(polygon(hall.polygon)).apply {
                addStringProperty("id", hall.id); addBooleanProperty("closed", hall.closed)
            }
        }), geometryOptions()))
        target.addLayer(FillLayer("hall-fill", "halls").withProperties(fillColor("#FFFFFF"), fillOpacity(interpolate(linear(), zoom(), stop(14, .05), stop(17, 1)))))
        target.addLayer(FillLayer("closed-halls", "halls").withFilter(eq(get("closed"), literal(true)))
            .withProperties(fillColor("#D8D7D2")))
        target.addLayer(LineLayer("hall-edge", "halls").withProperties(lineColor("#918B82"), lineWidth(1.5f), lineOpacity(interpolate(linear(), zoom(), stop(14, 0), stop(17, 1)))))
        target.addSource(GeoJsonSource("connections", collection(venue.connections.map {
            Feature.fromGeometry(LineString.fromLngLats(it.points.map { p -> p.geoPoint() }))
        }), geometryOptions()))
        target.addLayer(LineLayer("connection-casing", "connections").withProperties(lineColor("#FFFFFF"), lineWidth(7f)))
        target.addLayer(LineLayer("connection-lines", "connections").withProperties(lineColor("#CF523B"), lineWidth(3.5f), lineDasharray(arrayOf(2f, 1.2f))))
        listOf("tables", "matched", "selected", "block-labels", "table-labels", "selected-place").forEach {
            target.addSource(GeoJsonSource(it, collection(emptyList()), geometryOptions()))
        }
        target.addLayer(FillLayer("table-fill", "tables").withProperties(fillColor("#D3D6CD"), fillOutlineColor("#8A9187")).apply { minZoom = 17f })
        target.addLayer(FillLayer("matched-fill", "matched").withProperties(fillColor("#555555"), fillOutlineColor("#171717")).apply { minZoom = 17f })
        target.addLayer(FillLayer("selected-fill", "selected").withProperties(fillColor("#CF523B")))
        target.addLayer(LineLayer("selected-edge", "selected").withProperties(lineColor("#CF523B"), lineWidth(3f)))
        target.addLayer(CircleLayer("place-marker", "selected-place").withProperties(circleColor("#CF523B"), circleRadius(7f), circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f)))
        // Local font sprites avoid a network glyph service and retain CJK labels offline.
        (venue.tables.map { it.mapLabel } + venue.labels.map { it.text }).distinct().forEach {
            target.addImage("label-$it", labelBitmap(it))
        }
        target.addLayer(SymbolLayer("table-numbers", "table-labels").withProperties(
            iconImage(get("label")), iconSize(1.0f), iconAllowOverlap(false), iconPadding(2f),
        ).apply { minZoom = 19.5f })
        target.addLayer(SymbolLayer("blocks", "block-labels").withProperties(
            iconImage(get("label")), iconSize(1.35f), iconAllowOverlap(false), iconPadding(5f),
        ).apply { minZoom = 17.5f })
        val places = venue.places.map { place ->
            val closed = venue.halls.find { it.id == place.id }?.closed == true
            val caption = when (place.kind) {
                "hall" -> place.name
                "station" -> place.name
                else -> "${place.name}\n${place.level}"
            }
            target.addImage("place-${place.id}", labelBitmap(caption, if (place.kind == "hall") 36f else 30f,
                if (closed) Color.rgb(103, 103, 100) else Color.rgb(42, 42, 40)))
            Feature.fromGeometry(place.point.geoPoint()).apply {
                addStringProperty("id", place.id); addStringProperty("kind", place.kind); addStringProperty("label", "place-${place.id}")
            }
        }
        target.addSource(GeoJsonSource("places", collection(places)))
        target.addLayer(SymbolLayer("place-labels", "places").withFilter(neq(get("kind"), literal("hall"))).withProperties(
            iconImage(get("label")), iconAllowOverlap(false), iconPadding(6f),
        ).apply { minZoom = 14f })
        // Hall names take placement priority over nearby secondary landmarks.
        // The west/south labels previously overlapped their own 1F sub-halls.
        target.addLayer(SymbolLayer("hall-labels", "places").withFilter(all(eq(get("kind"), literal("hall")),
            not(match(get("id"), literal(false), stop("west1", true), stop("west2", true), stop("south1", true), stop("south2", true))))).withProperties(
            iconImage(get("label")), iconAllowOverlap(false), iconPadding(2f),
        ).apply { maxZoom = 18.8f })
        target.addLayer(SymbolLayer("subhall-labels", "places").withFilter(match(get("id"), literal(false),
            stop("west1", true), stop("west2", true), stop("south1", true), stop("south2", true))).withProperties(
            iconImage(get("label")), iconAllowOverlap(false), iconPadding(6f),
        ).apply { minZoom = 17.5f; maxZoom = 18.8f })
        NavigationStyle.attach(target)
        avatarStyle.attach(target)
        tourStyle.attach(target)
        indoorStyle.attach(target)
    }

    suspend fun updateAvatars(context: android.content.Context, markers: List<BoothAvatar>) { style?.let { avatarStyle.update(context, it, markers) } }

    fun updateNavigation(overlay: GuideOverlay?) { style?.let { NavigationStyle.update(it, overlay, strings) } }
    fun updateTour(stops: List<TourStop>, level: String? = null) { style?.let { tourStyle.update(it, stops, level) } }
    fun updateAccuracy(fix: NavigationFix?) { style?.let { NavigationStyle.updateAccuracy(it, fix) } }

    fun updateHeading(point: PlanPoint?, heading: DeviceHeading) { style?.let { NavigationStyle.updatePosition(it, point, heading) } }

    fun updateIndoor(building: IndoorBuilding?, level: String?, overlay: GuideOverlay?) {
        val target = style ?: return
        indoorStyle.update(target, level, overlay)
        target.getLayer("hall-labels")?.setProperties(iconOffset(arrayOf(0f, if (building != null) -34f else 0f)))
        listOf("connection-casing", "connection-lines").forEach {
            target.getLayer(it)?.setProperties(lineOpacity(if (level == null || level == "2F") 1f else .15f))
        }
        // Keep the shared building footprint, but clearly label what this floor actually contains.
        indoor.buildings.forEach { item ->
            val caption = if (item.id == building?.id && level != null) item.levels.first { it.id == level }.let { "${it.label}\n${it.id}" }
                else venue.placesById.getValue(item.hall).name
            target.addImage("place-${item.hall}", labelBitmap(caption, 36f))
        }
    }

    fun update(day: Int, matched: Set<String>, selected: String?, place: String?, showConnections: Boolean, level: String? = null) {
        val target = style ?: return
        val tables = venue.tables.filter { day in it.days && (level == null || it.level == level) }
        fun set(id: String, features: List<Feature>) = target.getSourceAs<GeoJsonSource>(id)?.setGeoJson(collection(features))
        set("tables", tables.map { it.feature() })
        set("matched", tables.filter { it.id in matched }.map { it.feature() })
        set("selected", tables.filter { it.id == selected }.map { it.feature() })
        set("selected-place", listOfNotNull(venue.placesById[place]?.let { Feature.fromGeometry(it.point.geoPoint()) }))
        set("table-labels", tables.map { table -> Feature.fromGeometry(table.center.geoPoint()).apply {
            addStringProperty("label", "label-${table.mapLabel}")
        } })
        val openBlocks = tables.map { it.routingArea to it.labelGroup }.toSet()
        set("block-labels", venue.labels.filter { (it.hall to it.text) in openBlocks }.map { label -> Feature.fromGeometry(label.point.geoPoint()).apply {
            addStringProperty("label", "label-${label.text}")
        } })
        listOf("connection-casing", "connection-lines").forEach { id ->
            target.getLayer(id)?.setProperties(visibility(if (showConnections) Property.VISIBLE else Property.NONE))
        }
    }
}

internal fun labelBitmap(text: String, size: Float = 32f, color: Int = Color.rgb(42, 42, 40)): Bitmap {
    val lines = text.split('\n')
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = Typeface.create("sans-serif", Typeface.BOLD) }
    val width = ceil(lines.maxOf { paint.measureText(it) }).toInt() + 16
    val lineHeight = size + 10
    val bitmap = mapBitmap(width, (lineHeight * lines.size + 12).toInt())
    val canvas = Canvas(bitmap)
    lines.forEachIndexed { index, line ->
        val baseline = 6 + lineHeight * (index + .5f) - (paint.ascent() + paint.descent()) / 2
        val left = (width - paint.measureText(line)) / 2
        paint.color = Color.WHITE; paint.style = Paint.Style.STROKE; paint.strokeWidth = 5f
        canvas.drawText(line, left, baseline, paint)
        paint.color = color; paint.style = Paint.Style.FILL
        canvas.drawText(line, left, baseline, paint)
    }
    return bitmap
}
