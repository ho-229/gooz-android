package app.gooz.android.map.render

import android.content.ComponentCallbacks
import android.content.res.Configuration
import android.graphics.RectF
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.gooz.android.R
import app.gooz.android.data.TourStop
import app.gooz.android.i18n.*
import app.gooz.android.map.*
import app.gooz.android.map.booths.MapClue
import app.gooz.android.map.position.DeviceHeading
import app.gooz.android.map.routing.*
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.*

internal data class CameraCommand(val serial: Int, val target: String, val group: AddressGroup? = null, val level: String? = null)

@Composable
internal fun NativeVenueMap(
    venue: VenueMap, day: Int, matched: Set<String>, selected: String?, selectedPlace: String?, showConnections: Boolean, command: CameraCommand,
    camera: List<Double>, onCamera: (List<Double>) -> Unit, onSelect: (String) -> Unit,
    onSelectPlace: (String) -> Unit, onReady: () -> Unit, onError: (String) -> Unit, modifier: Modifier,
    navigation: GuideOverlay? = null,
    onGesture: () -> Unit = {},
    indoor: IndoorCatalog = IndoorCatalog.EMPTY, building: IndoorBuilding? = null, viewedLevel: String? = null,
    onTransfer: (String) -> Unit = {},
    bottomCover: Dp = 0.dp, leftCover: Dp = 0.dp, tourStops: List<TourStop> = emptyList(), followedClues: List<MapClue> = emptyList(),
    onAr: (() -> Unit)? = null,
    deviceFix: NavigationFix? = null, measurement: NavigationFix? = null, deviceHeading: DeviceHeading = DeviceHeading(),
    selectedGroup: AddressGroup? = null, onGroup: (AddressGroup) -> Unit = {},
) {
    val strings = rememberStrings()
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val viewport = remember(leftCover, bottomCover, density) {
        with(density) { doubleArrayOf(leftCover.toPx().toDouble(), 0.0, 0.0, bottomCover.toPx().toDouble()) }
    }
    val latestCamera by rememberUpdatedState(onCamera)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestGroup by rememberUpdatedState(onGroup)
    val latestSelectPlace by rememberUpdatedState(onSelectPlace)
    val latestReady by rememberUpdatedState(onReady)
    val latestError by rememberUpdatedState(onError)
    val latestGesture by rememberUpdatedState(onGesture)
    val latestTransfer by rememberUpdatedState(onTransfer)
    val mapView = remember(venue) {
        MapLibre.getInstance(context)
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)
            .attributionEnabled(false).logoEnabled(false).tiltGesturesEnabled(false)).apply {
            contentDescription = strings[R.string.text_indoor_and_outdoor_map_zoom_rotate_pan_and_select_halls_stations, venue.event]
            onCreate(null)
        }
    }
    var map by remember(mapView) { mutableStateOf<MapLibreMap?>(null) }
    var renderer by remember(mapView) { mutableStateOf<VenueStyle?>(null) }
    var appliedCommand by remember(mapView) { mutableIntStateOf(command.serial) }
    var loadTables by remember(mapView) { mutableStateOf(false) }
    var positioned by remember(mapView) { mutableStateOf(false) }
    var browsed by remember(mapView) { mutableStateOf(false) }
    val restoredCamera = remember(mapView) { camera.toList() }
    DisposableEffect(mapView, lifecycle) {
        var disposed = false
        var started = false
        var resumed = false
        fun sync() {
            val state = lifecycle.currentState
            if (!state.isAtLeast(Lifecycle.State.RESUMED) && resumed) { mapView.onPause(); resumed = false }
            if (!state.isAtLeast(Lifecycle.State.STARTED) && started) { mapView.onStop(); started = false }
            if (state.isAtLeast(Lifecycle.State.STARTED) && !started) { mapView.onStart(); started = true }
            if (state.isAtLeast(Lifecycle.State.RESUMED) && !resumed) { mapView.onResume(); resumed = true }
        }
        val observer = LifecycleEventObserver { _, _ -> sync() }
        lifecycle.addObserver(observer)
        sync()
        val memory = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
            override fun onLowMemory() = mapView.onLowMemory()
        }
        context.registerComponentCallbacks(memory)
        val failure = MapView.OnDidFailLoadingMapListener { if (!disposed) latestError(strings[R.string.text_map_failed_to_load_try_again]) }
        mapView.addOnDidFailLoadingMapListener(failure)
        mapView.getMapAsync { native ->
            if (!disposed) {
                native.uiSettings.setCompassFadeFacingNorth(false)
                val compassMargin = with(density) { 12.dp.roundToPx() }
                native.uiSettings.setCompassMargins(0, compassMargin, compassMargin, 0)
                native.setMinZoomPreference(14.0)
                native.setMaxZoomPreference(22.0)
                native.setLatLngBoundsForCameraTarget(venue.bounds.latLngBounds())
                // Warm the booth layer just before it becomes visible at zoom 17.
                fun checkTableZoom() {
                    if (!loadTables && native.cameraPosition.zoom >= 16.5) loadTables = true
                }
                native.addOnCameraMoveListener { checkTableZoom() }
                checkTableZoom()
                native.addOnCameraMoveStartedListener { reason ->
                    if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) { browsed = true; latestGesture() }
                }
                native.addOnCameraIdleListener {
                    if (!disposed && positioned) native.cameraPosition.let { c -> c.target?.let { p -> latestCamera(listOf(p.latitude, p.longitude, c.zoom, c.bearing)) } }
                }
                native.addOnMapClickListener { coordinate ->
                    val point = native.projection.toScreenLocation(coordinate)
                    val stop = native.queryRenderedFeatures(RectF(point.x - 16, point.y - 16, point.x + 16, point.y + 16), "tour-stop-markers").firstOrNull()
                    if (stop != null) { latestSelect(stop.getStringProperty("id")); return@addOnMapClickListener true }
                    val transfer = native.queryRenderedFeatures(RectF(point.x - 18, point.y - 18, point.x + 18, point.y + 18), "indoor-transfer-icons", "indoor-transfer-next").firstOrNull()
                    if (transfer != null) { latestTransfer(transfer.getStringProperty("id")); return@addOnMapClickListener true }
                    val avatar = native.queryRenderedFeatures(point, "followed-avatar-markers").firstOrNull()
                    if (avatar != null) { latestSelect(avatar.getStringProperty("id")); return@addOnMapClickListener true }
                    val label = native.queryRenderedFeatures(point, "address-child-labels", "blocks", "hall-labels", "subhall-labels").firstOrNull()
                    if (label != null) {
                        if (label.hasProperty("tableId")) latestSelect(label.getStringProperty("tableId"))
                        else if (label.hasProperty("groupId")) latestGroup(venue.addressTree.byId.getValue(label.getStringProperty("groupId")))
                        else latestSelectPlace(label.getStringProperty("id"))
                        return@addOnMapClickListener true
                    }
                    val exact = native.queryRenderedFeatures(point, "table-fill")
                    val hit = exact.firstOrNull() ?: native.queryRenderedFeatures(RectF(point.x-8, point.y-8, point.x+8, point.y+8), "table-fill").firstOrNull()
                    if (hit != null) { latestSelect(hit.getStringProperty("id")); true }
                    else {
                        val place = native.queryRenderedFeatures(RectF(point.x-12, point.y-12, point.x+12, point.y+12), "place-labels", "hall-labels").firstOrNull()
                            ?: native.queryRenderedFeatures(point, "hall-fill").firstOrNull()
                        place?.getStringProperty("id")?.let(latestSelectPlace)
                        place != null
                    }
                }
                val styleBuilder = Style.Builder()
                if (venue.basemap == "venue-only") styleBuilder.fromJson("""{"version":8,"sources":{},"layers":[{"id":"background","type":"background","paint":{"background-color":"#f7f7f4"}}]}""")
                else styleBuilder.fromUri("asset://maps/outdoor/style.json")
                native.setStyle(styleBuilder) { style ->
                    if (!disposed) {
                        renderer = VenueStyle(venue, indoor, strings).also { it.attach(style) }
                        map = native
                        latestReady()
                    }
                }
            }
        }
        onDispose {
            disposed = true
            lifecycle.removeObserver(observer)
            context.unregisterComponentCallbacks(memory)
            mapView.removeOnDidFailLoadingMapListener(failure)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            mapView.onDestroy()
        }
    }
    val showTables = loadTables || selectedGroup != null
    LaunchedEffect(renderer, day, viewedLevel, showTables) { if (showTables) renderer?.updateTables(day, viewedLevel) }
    LaunchedEffect(renderer, day, viewedLevel, matched) { renderer?.updateMatched(day, viewedLevel, matched) }
    LaunchedEffect(renderer, day, viewedLevel, selected, selectedPlace, selectedGroup) { renderer?.updateSelection(day, viewedLevel, selected, selectedPlace, selectedGroup) }
    LaunchedEffect(renderer, showConnections) { renderer?.showConnections(showConnections) }
    val avatars = remember(followedClues, camera, viewedLevel) {
        if ((camera.getOrNull(2) ?: 0.0) < 18.5) emptyList()
        else boothAvatars(followedClues.filter { viewedLevel == null || venue.byId[it.tableId]?.level == viewedLevel }, venue, PlanPoint(camera[1], camera[0]))
    }
    LaunchedEffect(renderer, avatars) { renderer?.updateAvatars(context, avatars) }
    LaunchedEffect(renderer, tourStops, viewedLevel) { renderer?.updateTour(tourStops, viewedLevel) }
    LaunchedEffect(map, bottomCover, leftCover, density) {
        // Apply immediately: lazy setPadding can leave the last stationary position
        // outside the visible viewport when the drawer collapses after arrival.
        map?.moveCamera(CameraUpdateFactory.paddingTo(viewport[0], viewport[1], viewport[2], viewport[3]))
        if (positioned && !browsed && navigation?.follow != true) {
            map?.focus(venue, command, day, navigation, viewport, deviceFix?.point ?: measurement?.point)
        }
    }
    LaunchedEffect(renderer, navigation?.previousTrail, navigation?.guiding, navigation?.route, navigation?.displayPath, navigation?.displayMetres, navigation?.progress?.metres, navigation?.progress?.level, navigation?.activeStep, navigation?.viewedLevel) { renderer?.updateNavigation(navigation) }
    val measured = measurement?.takeIf { viewedLevel == null || it.level == viewedLevel }
    LaunchedEffect(renderer, measured) { renderer?.updateAccuracy(measured) }
    val marker = navigation?.progress?.point ?: deviceFix?.point ?: measured?.point
    val markerLevel = navigation?.progress?.level ?: deviceFix?.level ?: measured?.level
    val heading = if (deviceFix != null || measured != null) deviceHeading else navigation?.heading ?: DeviceHeading()
    LaunchedEffect(renderer, marker, markerLevel, heading, viewedLevel) {
        renderer?.updateHeading(marker.takeIf { viewedLevel == null || markerLevel == viewedLevel }, heading)
    }
    LaunchedEffect(renderer, building, viewedLevel, navigation?.route, navigation?.displayPath, navigation?.progress?.step, navigation?.progress?.arrived) { renderer?.updateIndoor(building, viewedLevel, navigation) }
    LaunchedEffect(map, positioned, marker, navigation?.progress?.point, navigation?.follow, bottomCover, leftCover) {
        val native = map ?: return@LaunchedEffect
        if (positioned && navigation?.follow == true) marker?.let { point ->
            native.easeCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder()
                .target((if (navigation.progress != null) navigation.cameraAnchor(point) else point).latLng()).zoom(navigation.cameraZoom()).bearing(0.0).padding(viewport).build()), 100)
        }
    }
    LaunchedEffect(map, command) {
        val native = map ?: return@LaunchedEffect
        // Compose may resize the native viewport when the detail panel opens.
        // Fit bounds after layout, otherwise Android's previous viewport clips halls.
        withFrameNanos { }; withFrameNanos { }
        if (!positioned) {
            if (restoredCamera.size == 4 && restoredCamera.all { it.isFinite() } && venue.contains(PlanPoint(restoredCamera[1], restoredCamera[0]))) native.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder()
                .target(LatLng(restoredCamera[0], restoredCamera[1])).zoom(restoredCamera[2]).bearing(restoredCamera[3]).padding(viewport).build()))
            else native.focus(venue, command, day, navigation, viewport, deviceFix?.point ?: measurement?.point)
            positioned = true
            appliedCommand = command.serial
        } else if (appliedCommand != command.serial) {
            browsed = false
            native.focus(venue, command, day, navigation, viewport, deviceFix?.point ?: measurement?.point)
            appliedCommand = command.serial
        }
    }
    BoxWithConstraints(modifier) {
        key(mapView) { AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize()) }
        if (onAr != null && marker != null && (viewedLevel == null || markerLevel == viewedLevel)) {
            var anchor by remember { mutableStateOf<android.graphics.PointF?>(null) }
            DisposableEffect(map, marker, mapView) {
                val listener = MapLibreMap.OnCameraMoveListener {
                    anchor = map?.projection?.toScreenLocation(marker.latLng())
                }
                val layout = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> listener.onCameraMove() }
                mapView.addOnLayoutChangeListener(layout)
                map?.addOnCameraMoveListener(listener)
                listener.onCameraMove()
                onDispose { map?.removeOnCameraMoveListener(listener); mapView.removeOnLayoutChangeListener(layout) }
            }
            val right = maxWidth - 56.dp
            val bottom = maxHeight - bottomCover - 48.dp
            val point = anchor
            if (point != null) {
                val x = with(density) { point.x.toDp() } - 28.dp
                val y = with(density) { point.y.toDp() } + 10.dp
                if (x in leftCover..right && y in 0.dp..bottom) {
                    TextButton(onAr, Modifier.absoluteOffset(x, y).size(56.dp,48.dp).testTag("position-calibrate").semantics { contentDescription = strings[R.string.ar_open] },
                        contentPadding = PaddingValues(0.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
                        Surface(shape = MaterialTheme.shapes.large, shadowElevation = 2.dp) {
                            Text("AR", Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

private fun MapLibreMap.focus(venue: VenueMap, command: CameraCommand, day: Int, navigation: GuideOverlay?, viewport: DoubleArray, position: PlanPoint?) {
    // Bounds updates persist their padding. Always start from the layout's insets,
    // never from the previous camera fit (which already includes its margin).
    moveCamera(CameraUpdateFactory.paddingTo(viewport[0], viewport[1], viewport[2], viewport[3]))
    val target = command.group?.placeId ?: command.target
    command.group?.let { block ->
        val points = venue.halls.firstOrNull { it.id == block.placeId }?.polygon
            ?: venue.addressTree.members(block).filter { day in it.days && (command.level == null || it.level == command.level) }.flatMap { it.polygon }.toList()
        if (points.isNotEmpty()) {
            fitVisibleBounds(LatLngBounds.Builder().includes(points.map { it.latLng() }).build(), 36, viewport)
            return
        }
    }
    if (target == "device-location") {
        position?.let { moveCamera(CameraUpdateFactory.newLatLngZoom(it.latLng(), 19.0)) }
        return
    }
    if (target.startsWith("guide-") && navigation != null) {
        if (target == "guide-location") {
            val point = navigation.progress?.point?.let { navigation.cameraAnchor(it) } ?: position ?: navigation.route.origin.point
            moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder()
                .target(point.latLng()).zoom(navigation.cameraZoom()).bearing(0.0).build()))
            return
        }
        val step = if (target == "guide-step") navigation.activeStep?.let { navigation.route.steps.getOrNull(it) } else null
        if (step?.kind == GuideKind.BOOTH) {
            moveCamera(CameraUpdateFactory.newLatLngZoom(step.to.point.latLng(), 20.0))
            return
        }
        val displayRoute = navigation.displayPath?.route ?: navigation.route
        val points = (if (step == null) listOf(displayRoute.origin.point) + displayRoute.steps.flatMap { listOf(it.to.point) + it.geometry }
            else listOf(step.from.point, step.to.point) + step.geometry).distinct()
        if (points.size < 2 || (points.maxOf { it.x } - points.minOf { it.x } < .0001 && points.maxOf { it.y } - points.minOf { it.y } < .0001)) {
            moveCamera(CameraUpdateFactory.newLatLngZoom(points.first().latLng(), 17.8))
        } else fitVisibleBounds(LatLngBounds.Builder().includes(points.map { it.latLng() }).build(), 64, viewport)
        return
    }
    val table = venue.byId[target]
    val hall = venue.halls.find { it.id == target }
    val place = venue.placesById[target]
    if (table != null) animateCamera(CameraUpdateFactory.newLatLngZoom(table.center.latLng(), 20.0))
    else if (target == "campus") fitVisibleBounds(venue.overview.latLngBounds(), 36, viewport)
    else if (hall == null && place != null) animateCamera(CameraUpdateFactory.newLatLngZoom(place.point.latLng(), 17.8))
    else {
        val points = (hall?.let { listOf(it) } ?: venue.halls.filter { target != "east" || it.id.startsWith("east") }).flatMap { it.polygon }
        val bounds = LatLngBounds.Builder().includes(points.map { it.latLng() }).build()
        fitVisibleBounds(bounds, 36, viewport)
    }
}

private fun MapLibreMap.fitVisibleBounds(bounds: LatLngBounds, margin: Int, inset: DoubleArray) {
    moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, inset[0].toInt() + margin,
        inset[1].toInt() + margin, inset[2].toInt() + margin, inset[3].toInt() + margin))
}

private fun List<Double>.latLngBounds() = LatLngBounds.Builder()
    .include(LatLng(this[1], this[0])).include(LatLng(this[3], this[2])).build()

private fun GuideOverlay.cameraAnchor(position: PlanPoint): PlanPoint = tracking?.takeUnless { progress?.offRoute == true || progress?.seekingWalkway == true }?.pointAt((progress?.metres ?: 0.0) + 15.0)
    ?.let { position.interpolate(it, .35) } ?: position

private fun GuideOverlay.cameraZoom(): Double {
    val active = tracking?.segments?.firstOrNull { it.end > (progress?.metres ?: 0.0) + .1 }
    return when {
        active?.floorChange == true -> 17.2
        (tracking?.remaining(progress ?: RouteProgress()) ?: 200.0) < 90 -> 19.0
        else -> 18.2
    }
}
