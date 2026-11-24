package app.gooz.android.map.render

import android.content.Context
import android.graphics.*
import app.gooz.android.data.Account
import app.gooz.android.map.PlanPoint
import app.gooz.android.map.VenueMap
import app.gooz.android.map.booths.MapClue
import app.gooz.android.map.routing.distanceTo
import app.gooz.android.map.routing.interpolate
import app.gooz.android.ui.accountAvatarRequest
import coil3.SingletonImageLoader
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

internal data class BoothAvatar(val tableId: String, val point: PlanPoint, val account: Account, val count: Int,
    val needsConfirmation: Boolean = false) {
    val imageKey get() = "booth-avatar:$tableId:${account.key}:${account.avatarUrl}:$count:$needsConfirmation"
}

internal fun boothAvatars(clues: List<MapClue>, venue: VenueMap, center: PlanPoint): List<BoothAvatar> =
    clues.groupBy { it.tableId }.mapNotNull { (id, items) ->
        val table = venue.byId[id] ?: return@mapNotNull null
        if (table.center.distanceTo(center) > 160) return@mapNotNull null
        val accounts = items.map { it.profile.account }.distinctBy { it.key }.sortedBy { it.key }
        BoothAvatar(id, table.center, accounts.firstOrNull { it.avatarUrl != null } ?: accounts.first(), accounts.size,
            needsConfirmation = items.any { it.needsConfirmation })
    }.sortedBy { it.point.distanceTo(center) }.take(96)

/** Only nearby booths are decoded. The list and map share Coil's memory/disk caches. */
internal class FollowedAvatarStyle {
    private val images = linkedSetOf<String>()
    private val loaded = mutableSetOf<String>()
    fun attach(style: Style) {
        style.addSource(GeoJsonSource("followed-avatars", FeatureCollection.fromFeatures(emptyList())))
        style.addLayerBelow(SymbolLayer("followed-avatar-markers", "followed-avatars").withProperties(
            iconImage(get("image")), iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            iconSize(interpolate(linear(), zoom(), stop(18.5, .85), stop(20, 1.0), stop(22, 1.15))),
            iconAllowOverlap(false), iconIgnorePlacement(false), iconPadding(2f)
        ).apply { minZoom = 18.5f }, "navigation-position")
    }
    suspend fun update(context: Context, style: Style, markers: List<BoothAvatar>) = coroutineScope {
        val active = markers.map { it.imageKey }.toSet()
        // Remove expired sprites; camera movement never creates an unbounded style atlas.
        (images - active).forEach { style.removeImage(it); loaded.remove(it); images.remove(it) }
        markers.forEach { marker ->
            if (images.add(marker.imageKey)) style.addImage(marker.imageKey, avatarMarker(marker, null))
        }
        style.getSourceAs<GeoJsonSource>("followed-avatars")?.setGeoJson(FeatureCollection.fromFeatures(markers.map { marker ->
            Feature.fromGeometry(Point.fromLngLat(marker.point.x, marker.point.y)).apply {
                addStringProperty("id", marker.tableId); addStringProperty("image", marker.imageKey)
            }
        }))
        val limiter = Semaphore(4)
        markers.filter { it.imageKey !in loaded }.forEach { marker -> launch {
            limiter.withPermit {
                val request = accountAvatarRequest(context, marker.account)?.newBuilder()?.size(80, 80)?.allowHardware(false)?.build()
                val picture = request?.let { SingletonImageLoader.get(context).execute(it).image }
                val bitmap = withContext(Dispatchers.Default) { avatarMarker(marker, picture?.toBitmap()) }
                ensureActive()
                style.addImage(marker.imageKey, bitmap); loaded.add(marker.imageKey)
            }
        } }
    }
}

internal fun avatarMarker(marker: BoothAvatar, photo: Bitmap?): Bitmap = mapBitmap(80, 94).apply {
    val canvas = Canvas(this)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = Color.WHITE
    canvas.drawPath(Path().apply { moveTo(29f, 75f); lineTo(40f, 93f); lineTo(51f, 75f); close() }, paint)
    canvas.drawRoundRect(2f, 2f, 78f, 80f, 18f, 18f, paint)
    paint.color = Color.rgb(28, 28, 28)
    canvas.drawRoundRect(6f, 6f, 74f, 76f, 14f, 14f, paint)
    if (photo != null) {
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(6f, 6f, 74f, 76f, 14f, 14f, Path.Direction.CW) })
        val side = minOf(photo.width, photo.height)
        val source = Rect((photo.width - side) / 2, (photo.height - side) / 2, (photo.width + side) / 2, (photo.height + side) / 2)
        canvas.drawBitmap(photo, source, RectF(6f, 6f, 74f, 76f), paint); canvas.restore()
    } else {
        paint.color = Color.WHITE; paint.textSize = 32f; paint.textAlign = Paint.Align.CENTER
        val title = marker.account.title.trim().removePrefix("@").ifEmpty { "?" }
        canvas.drawText(String(Character.toChars(title.codePointAt(0))), 40f, 42f - (paint.ascent() + paint.descent()) / 2, paint)
    }
    if (marker.count > 1) {
        paint.color = Color.rgb(207, 82, 59); canvas.drawCircle(65f, 15f, 14f, paint)
        paint.color = Color.WHITE; paint.textSize = 17f; paint.textAlign = Paint.Align.CENTER; paint.typeface = Typeface.DEFAULT_BOLD
        canvas.drawText(if (marker.count > 99) "99+" else marker.count.toString(), 65f, 15f - (paint.ascent() + paint.descent()) / 2, paint)
    }
    if (marker.needsConfirmation) {
        val x = if (marker.count > 1) 15f else 65f
        paint.color = Color.WHITE; canvas.drawCircle(x, 15f, 15f, paint)
        paint.color = Color.rgb(28, 28, 28); canvas.drawCircle(x, 15f, 12f, paint)
        // A question-mark icon, separate from the shared-booth account count.
        paint.color = Color.WHITE; paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.6f; paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(Path().apply {
            moveTo(x - 3.5f, 11f); cubicTo(x - 3.5f, 6f, x + 5f, 6f, x + 3.5f, 12f)
            cubicTo(x + 3f, 14f, x, 14f, x, 17f)
        }, paint)
        paint.style = Paint.Style.FILL; canvas.drawCircle(x, 21f, 1.4f, paint)
    }
}
