package app.gooz.android.map.render

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.map.PlanPoint
import app.gooz.android.map.position.DeviceHeading
import app.gooz.android.map.position.HeadingStatus
import app.gooz.android.map.routing.*
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*

/** Continuous route overlay; draft routes remain explicitly labelled by the navigation UI. */
internal object NavigationStyle {
    private var lastCaptionStyle: Style? = null
    private var lastCaption = ""
    fun attach(style: Style) {
        listOf("position-uncertainty", "guide-traces", "guide-markers", "guide-position", "guide-directions").forEach {
            style.addSource(GeoJsonSource(it, FeatureCollection.fromFeatures(emptyList()), GeoJsonOptions().withTolerance(0f).withMaxZoom(22)))
        }
        style.addLayer(FillLayer("navigation-accuracy", "position-uncertainty").withProperties(
            fillColor("#CF523B"), fillOpacity(.14f), fillOutlineColor("#C35A46")))
        style.addLayer(LineLayer("guide-context", "guide-traces").withFilter(eq(get("active"), literal(false))).withProperties(
            lineColor("#626A73"), lineWidth(4.5f), lineOffset(-3f), lineOpacity(.9f), lineJoin(Property.LINE_JOIN_ROUND), lineCap(Property.LINE_CAP_ROUND)))
        style.addLayer(LineLayer("guide-casing", "guide-traces").withFilter(eq(get("active"), literal(true))).withProperties(lineColor("#FFFFFF"), lineWidth(10f),
            lineOffset(-3f), lineJoin(Property.LINE_JOIN_ROUND), lineCap(Property.LINE_CAP_ROUND)))
        RouteLineStyle.attach(style)
        style.addImage("guide-chevron", mapBitmap(28, 28).apply {
            val canvas = Canvas(this)
            val arrow = Path().apply { moveTo(5f, 20f); lineTo(14f, 8f); lineTo(23f, 20f) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(207, 82, 59); this.style = Paint.Style.STROKE; strokeWidth = 8f; strokeJoin = Paint.Join.ROUND }
            canvas.drawPath(arrow, paint); paint.color = Color.WHITE; paint.strokeWidth = 4f; canvas.drawPath(arrow, paint)
        })
        style.addLayer(SymbolLayer("guide-direction-arrows", "guide-directions").withProperties(iconImage("guide-chevron"), iconSize(.7f),
            iconOffset(arrayOf(4.3f, 0f)), iconRotate(get("bearing")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconPadding(12f)))
        style.addLayer(CircleLayer("guide-points", "guide-markers").withProperties(
            circleColor(switchCase(eq(get("target"), literal(true)), literal("#CF523B"), literal("#171717"))),
            circleRadius(8f), circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f)))
        style.addLayer(SymbolLayer("guide-origin-label", "guide-markers").withFilter(all(eq(get("target"), literal(false)), eq(get("caption"), literal(true))))
            .withProperties(iconImage("guide-origin-caption"), iconAllowOverlap(true), iconAnchor(Property.ICON_ANCHOR_TOP), iconOffset(arrayOf(0f, 14f))))
        style.addLayer(SymbolLayer("guide-destination-label", "guide-markers").withFilter(all(eq(get("target"), literal(true)), eq(get("caption"), literal(true))))
            .withProperties(iconImage("guide-destination-caption"), iconAllowOverlap(true), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconOffset(arrayOf(0f, -14f))))
        style.addImage("navigation-arrow", mapBitmap(64, 64).apply {
            val canvas = Canvas(this)
            val arrow = Path().apply { moveTo(32f, 6f); lineTo(54f, 54f); lineTo(32f, 43f); lineTo(10f, 54f); close() }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; this.style = Paint.Style.STROKE; strokeWidth = 8f }
            canvas.drawPath(arrow, paint); paint.style = Paint.Style.FILL; paint.color = Color.rgb(207, 82, 59); canvas.drawPath(arrow, paint)
        })
        style.addLayer(SymbolLayer("navigation-position", "guide-position").withFilter(eq(get("hasHeading"), literal(true))).withProperties(iconImage("navigation-arrow"), iconSize(1.0f),
            iconRotate(get("bearing")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconAllowOverlap(true), iconIgnorePlacement(true)))
        style.addLayer(CircleLayer("navigation-position-unknown", "guide-position").withFilter(eq(get("hasHeading"), literal(false))).withProperties(
            circleRadius(6f), circleColor("#CF523B"), circleStrokeColor("#FFFFFF"), circleStrokeWidth(2f)))
    }

    private class Geometry(val strokes: List<RouteStroke>, val lines: List<Feature>, val arrows: List<Feature>)

    private fun geometry(overlay: GuideOverlay?): Geometry {
        val route = overlay?.route
        val path = overlay?.displayPath ?: overlay?.tracking ?: route?.let(::TrackedRoute)
        val metres = overlay?.displayMetres ?: overlay?.progress?.metres ?: 0.0
        val changingFloor = path?.segments?.firstOrNull { it.end > metres }?.floorChange == true
        // While standing at a transfer, preview the next floor in the existing muted style.
        // Browsing an explicitly different floor still filters to that floor as usual.
        val showTransferExit = changingFloor && overlay?.progress != null &&
            (overlay.viewedLevel == null || overlay.viewedLevel == overlay.progress.level)
        val exitLevel = path?.segments?.firstOrNull { !it.floorChange && it.end > metres }?.level
        val traces = path?.highlight?.traces(metres, overlay?.activeStep)
            .orEmpty().filter { overlay?.viewedLevel == null || it.level == overlay.viewedLevel || (showTransferExit && it.active && it.level == exitLevel) }
        val history = overlay?.previousTrail.orEmpty().filter { overlay?.viewedLevel == null || it.level == overlay.viewedLevel }
        val strokes = history + path?.highlight?.strokes(traces).orEmpty()
        val lines = strokes.map { RouteLineStyle.feature(it, overlay?.progress?.level) }
        val arrows = traces.filter { it.active && it.a.distanceTo(it.b) >= 8 && (overlay?.progress == null || overlay.progress.level == it.level) }.flatMap { trace ->
            val count = (trace.a.distanceTo(trace.b) / 18).toInt().coerceIn(1, 80)
            (0 until count).map { index ->
                val point = trace.a.interpolate(trace.b, (index + .5) / count)
                Feature.fromGeometry(Point.fromLngLat(point.x, point.y)).apply { addNumberProperty("bearing", trace.a.bearingTo(trace.b)) }
            }
        }
        return Geometry(strokes, lines, arrows)
    }

    suspend fun update(style: Style, overlay: GuideOverlay?, strings: app.gooz.android.i18n.Strings) {
        val geometry = withContext(Dispatchers.Default) { geometry(overlay) }
        val route = overlay?.route
        val step = overlay?.activeStep?.let { route?.steps?.getOrNull(it) }
        val origin = step?.from ?: route?.origin
        val target = step?.to ?: route?.destination
        // A transfer already carries its floor-to-floor caption at this anchor.
        val transferNodes = route?.steps.orEmpty().filter { it.kind == GuideKind.FLOOR }
            .flatMap { listOf(it.from.id, it.to.id) }.toSet()
        val markers = if (origin != null && target != null) {
            val caption = "${origin.id}:${target.id}:${step != null}"
            if (lastCaptionStyle !== style || lastCaption != caption) {
                style.addImage("guide-origin-caption", labelBitmap(strings[R.string.text_n, if (step == null) strings[R.string.text_start] else strings[R.string.text_leg_start], origin.name, origin.level], 24f))
                style.addImage("guide-destination-caption", labelBitmap(strings[R.string.text_n_135, if (step == null) strings[R.string.text_destination_308] else strings[R.string.text_leg_destination], target.name, target.level], 24f, Color.rgb(180, 61, 41)))
                lastCaptionStyle = style; lastCaption = caption
            }
            (if (overlay?.guiding == true) listOf(target to true) else listOf(origin to false, target to true))
                .filter { overlay?.viewedLevel == null || it.first.level == overlay.viewedLevel }.map { (node, isTarget) ->
                Feature.fromGeometry(Point.fromLngLat(node.point.x, node.point.y)).apply {
                    addBooleanProperty("target", isTarget)
                    addBooleanProperty("caption", node.id !in transferNodes)
                }
            }
        } else emptyList()
        style.getSourceAs<GeoJsonSource>("guide-traces")?.setGeoJson(FeatureCollection.fromFeatures(geometry.lines))
        RouteLineStyle.update(style, geometry.strokes, geometry.lines, overlay?.progress?.level)
        style.getSourceAs<GeoJsonSource>("guide-directions")?.setGeoJson(FeatureCollection.fromFeatures(geometry.arrows))
        style.getSourceAs<GeoJsonSource>("guide-markers")?.setGeoJson(FeatureCollection.fromFeatures(markers))
    }

    fun updateAccuracy(style: Style, fix: NavigationFix?) {
        // Ground geometry keeps the reported radius in metres at every zoom and pitch.
        val area = fix?.takeIf { it.accuracyMetres > 0 }?.let {
            val ring = (0 until 64).map { index ->
                val angle = 2 * Math.PI * index / 64
                Point.fromLngLat(it.point.x + kotlin.math.cos(angle) * it.accuracyMetres / longitudeScale(it.point.y),
                    it.point.y + kotlin.math.sin(angle) * it.accuracyMetres / 111320.0)
            }
            Feature.fromGeometry(Polygon.fromLngLats(listOf(ring + ring.first())))
        }
        style.getSourceAs<GeoJsonSource>("position-uncertainty")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(area)))
    }

    fun updatePosition(style: Style, point: PlanPoint?, heading: DeviceHeading) {
        val position = point?.let { point -> Feature.fromGeometry(Point.fromLngLat(point.x, point.y)).apply {
            addNumberProperty("bearing", heading.degrees ?: 0.0)
            addBooleanProperty("hasHeading", heading.status == HeadingStatus.READY && heading.degrees != null)
        } }
        style.getSourceAs<GeoJsonSource>("guide-position")?.setGeoJson(FeatureCollection.fromFeatures(listOfNotNull(position)))
    }
}
