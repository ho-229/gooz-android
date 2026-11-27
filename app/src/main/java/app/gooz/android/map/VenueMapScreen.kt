package app.gooz.android.map

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.TourPlan
import app.gooz.android.data.TourStop
import app.gooz.android.data.VisitPriority
import app.gooz.android.i18n.*
import app.gooz.android.map.booths.*
import app.gooz.android.map.drawer.*
import app.gooz.android.map.position.*
import app.gooz.android.map.render.CameraCommand
import app.gooz.android.map.render.GuideOverlay
import app.gooz.android.map.render.NativeVenueMap
import app.gooz.android.map.routing.*
import app.gooz.android.map.tour.*
import app.gooz.android.ui.AppButton
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppIconButton
import app.gooz.android.ui.AppTextButton
import app.gooz.android.ui.AppTonalButton
import app.gooz.android.ui.IconLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val guideSaver = Saver<GuideSession, String>(save = { it.encode() }, restore = { GuideSession.decode(it) })

@Composable
internal fun VenueMapScreen(profiles: List<AccountProfile>, initialAddress: String?, initialDay: Int?, onBack: () -> Unit, onOpenProfile: (AccountProfile) -> Unit, followingContent: (@Composable () -> Unit)? = null, onSettings: () -> Unit = {}, packageKey: String, onMapSettings: () -> Unit = onSettings, preloaded: StartupMap? = null, active: Boolean = true, devicePosition: @Composable (PositionState, Boolean) -> Unit = { state, enabled -> DevicePosition(state, enabled) }) {
    // A package owns its loading state as well as its native view. A cancelled load
    // must never render the previous package under the next package's identity.
    key(packageKey) {
    val context = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }
    val language = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val cached = preloaded?.takeIf { it.key == packageKey && it.language == language && retry == 0 }
    val loaded by produceState(cached?.venue, retry, language, packageKey) {
        value = cached?.venue
        if (cached == null) value = withContext(Dispatchers.IO) { runCatching { loadVenue(context, packageKey, language) } }
    }
    BackHandler(enabled = active, onBack = onBack)
    val venue = loaded?.getOrNull()
    if (venue == null) {
        app.gooz.android.ui.LaunchSurface(loaded != null, { retry++ }, onMapSettings)
    } else key(packageKey) { VenueMapContent(venue.map, venue.navigator, venue.draft, venue.indoor, venue.previews, venue.outdoorStyle, profiles, initialAddress, initialDay, onBack, onOpenProfile, followingContent, onSettings, active, devicePosition) }
    }
}

@Composable
private fun VenueMapContent(venue: VenueMap, navigator: VenueNavigator, draft: RouteGeometry?, indoor: IndoorCatalog, previews: TourPreviewCache, outdoorStyle: String?, profiles: List<AccountProfile>, initialAddress: String?, initialDay: Int?, onBack: () -> Unit, onOpenProfile: (AccountProfile) -> Unit, followingContent: (@Composable () -> Unit)? = null, onSettings: () -> Unit = {}, active: Boolean, devicePosition: @Composable (PositionState, Boolean) -> Unit) {
    val strings = rememberStrings()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var day by rememberSaveable { mutableIntStateOf(initialDay ?: 1) }
    var query by rememberSaveable { mutableStateOf("") }
    val boothList = rememberLazyListState()
    var listScope by rememberSaveable { mutableStateOf("$day:$query") }
    LaunchedEffect(day, query) {
        val scope = "$day:$query"
        if (listScope != scope) { boothList.scrollToItem(0); listScope = scope }
    }
    var searchNotice by rememberSaveable { mutableStateOf(initialAddress?.let { address ->
        val target = venue.candidates(address, day).singleOrNull() ?: venue.candidates(address).singleOrNull()
        when {
            target == null -> strings[R.string.text_no_map_location_found_for_check_the_artist_s_original_clue, address]
            day !in target.days -> strings[R.string.text_is_closed_on_day_switch_the_event_day, address, day]
            else -> null
        }
    }) }
    val context = LocalContext.current
    LaunchedEffect(searchNotice) {
        searchNotice?.let { app.gooz.android.ui.SystemNotice.show(context, it); searchNotice = null }
    }
    var selected by rememberSaveable { mutableStateOf(initialAddress?.let { venue.resolve(it, day) }) }
    var selectedAreaId by rememberSaveable { mutableStateOf<String?>(null) }
    var returnGroupId by rememberSaveable { mutableStateOf<String?>(null) }
    var atAddressRoot by rememberSaveable { mutableStateOf(false) }
    var browsingGroup by rememberSaveable { mutableStateOf(false) }
    val selectedGroup = selectedAreaId?.takeIf { browsingGroup }?.let(venue.addressTree.byId::get)
    val placeId = if (selectedGroup == null) selectedAreaId else selectedGroup.placeId
    var showConnections by rememberSaveable { mutableStateOf(true) }
    var camera by rememberSaveable { mutableStateOf(emptyList<Double>()) }
    var commandSerial by rememberSaveable { mutableIntStateOf(0) }
    var commandTarget by rememberSaveable { mutableStateOf(selected ?: "campus") }
    var info by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var renderError by remember { mutableStateOf<String?>(null) }
    var renderKey by remember { mutableIntStateOf(0) }
    var guide by rememberSaveable(stateSaver = guideSaver) { mutableStateOf(GuideSession()) }
    var selectedOrigin by rememberSaveable { mutableStateOf(navigator.nodes.firstOrNull()?.id.orEmpty()) }
    var previewStep by rememberSaveable { mutableStateOf<Int?>(null) }
    var endingGuide by rememberSaveable { mutableStateOf(false) }
    var manualBuilding by rememberSaveable { mutableStateOf<String?>(null) }
    var manualLevel by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTransfer by rememberSaveable { mutableStateOf<String?>(null) }
    val drawerPageState = rememberSaveableStateHolder()
    var navigation by rememberNavigationState()
    var drawerRequest by rememberSaveable { mutableIntStateOf(0) }
    var drawerTab by rememberSaveable { mutableStateOf(if (initialAddress == null) "tour" else "search") }
    val activeDrawerTab = drawerTab
    var tour by rememberTourState(venue.event, day)
    val history = rememberTourHistory(venue.event, day)
    var editingAccount by rememberSaveable { mutableStateOf<String?>(null) }
    var locations by rememberBoothLocations(venue.event)
    val resolvedProfiles by produceState(profiles, profiles, venue, locations) {
        value = withContext(Dispatchers.Default) { venueProfiles(profiles, venue, locations) }
    }
    var cluePriorities by rememberCluePriorities(venue.event, day)


    var dragStart by remember(day) { mutableStateOf<List<TourStop>?>(null) }
    val position = rememberSaveable(saver = Saver<PositionState, List<String>>(
        save = { listOf(it.mode.name, it.floor) },
        restore = { PositionState(it[1]).apply { select(if (it[0] == PositionMode.OFF.name) PositionMode.OFF else PositionMode.DEVICE) } }
    )) {
        PositionState(venue.tables.firstOrNull()?.level ?: navigator.nodes.firstOrNull()?.level.orEmpty())
    }
    val startPositioning = rememberStartPositioning(position)
    devicePosition(position, active)
    val observation = position.observation
    LaunchedEffect(observation) {
        if (observation != null) {
            kotlinx.coroutines.delay((observation.timeMillis + 6000 - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
            position.observation = null
        }
    }
    val fix = if (position.mode == PositionMode.LANDMARKS) position.fix ?: observation else observation ?: position.fix
    // Approximate readings can locate the start. Only fix is fed to route matching and AR tracking.
    val startReading = fix ?: position.measurement
    val here = remember(startReading?.point, startReading?.level) { startReading?.let { TourLocation(it.point, it.level) } }
    val eligibleOrigin = here?.takeIf { venue.contains(it.point) }
    var lastOrigin by remember(position.mode) { mutableStateOf<TourLocation?>(null) }
    val walkingLocation = eligibleOrigin?.let { current ->
        lastOrigin?.takeIf { it.level == current.level && it.point.distanceTo(current.point) < 8 } ?: current
    }
    SideEffect { lastOrigin = walkingLocation }
    val verifyOrigin = walkingLocation == null && position.needsCalibration &&
        (startReading == null || venue.mayContain(startReading))
    var verifyingOrigin by remember { mutableStateOf(false) }
    var confirmedStart by remember(day, guide, tour, activeDrawerTab, active) { mutableStateOf<TourLocation?>(null) }
    val tourPlanner = remember(draft) { draft?.let { TourPlanner(venue, navigator, it) } }
    val scope = rememberCoroutineScope()
    var sorting by remember { mutableStateOf(false) }
    var tourError by remember { mutableStateOf<String?>(null) }
    var tourActive by rememberSaveable { mutableStateOf(false) }
    var sessionPlan by rememberSaveable { mutableStateOf("") }
    var sessionLocation by rememberSaveable { mutableStateOf("") }
    val previewLocation = if (tourActive) TourLocation.decode(sessionLocation) else confirmedStart ?: walkingLocation
    val previewRequest = remember(tour.entryId, tour.admissionId, tour.stops, sessionPlan, tourActive, day) {
        if (tourActive) TourPlan.decode(sessionPlan) else
            tour.copy(stops = tour.pending.map { it.copy(priority = VisitPriority.NORMAL) }, resumeId = null)
    }
    val tourPreview by produceState<Triple<Pair<TourPlan, TourLocation?>, Int, Result<PreparedTour?>>?>(null, previewRequest, previewLocation, day, tourPlanner, navigation.legOrigins, tourActive) {
        val origins = if (tourActive) navigation.legOrigins else emptyMap()
        val result = withContext(Dispatchers.Default) {
            runCatching {
                when {
                    tourPlanner == null -> null
                    tourActive || previewLocation != null -> tourPlanner.prepare(previewRequest, day, previewLocation, origins)
                    previewRequest.admission(venue, day) != null -> previews.prepare(tourPlanner, previewRequest, day)
                    else -> null
                }
            }
        }
        value = Triple(previewRequest to previewLocation, day, result)
    }
    val previewResult = tourPreview?.takeIf { it.first == (previewRequest to previewLocation) && it.second == day }?.third
    val preparedTour = previewResult?.getOrNull()
    val trackedTour = preparedTour?.path
    val tourRoute = trackedTour?.route
    fun updateTour(value: TourPlan) {
        if (sorting) return
        if (dragStart == null) history.value = history.value.record(tour.stops, value.stops)
        tour = value; tourError = null
    }
    fun sortTour(value: TourPlan) {
        if (value.admission(venue, day) == null) startPositioning()
        if (tourPlanner == null || sorting || (walkingLocation == null && value.admission(venue, day) == null)) return
        sorting = true; tourError = null
        val original = tour; val requestedDay = day; val requestedLocation = walkingLocation
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { tourPlanner.order(value.copy(resumeId = null), requestedDay, requestedLocation) } }
            if (day == requestedDay && tour == original && walkingLocation == requestedLocation) result.onSuccess {
                history.value = history.value.record(tour.stops, it.stops); tour = it
            }.onFailure { tourError = (it as? UiException)?.text?.let(strings::resolve) ?: strings[R.string.text_unable_to_plan_this_route_try_another_start] }
            sorting = false
        }
    }
    val navigating = guide.stage != GuideStage.BROWSE
    val previewing = guide.stage == GuideStage.ORIGIN || guide.stage == GuideStage.PREVIEW
    val routeStart = confirmedStart ?: walkingLocation
    val originSession = if (previewing && routeStart != null)
        guide.copy(originId = "current-location", currentOrigin = routeStart) else guide
    val request = originSession.copy(stage = GuideStage.ORIGIN)
    val guideOrigin = request.currentOrigin ?: navigator.byId[request.originId]?.takeIf {
        it.id in navigator.publicNodes || venue.admissions.any { gate -> gate.nodeId == it.id }
    }?.let { TourLocation(it.point, it.level) }
    val requiresGate = remember(guideOrigin, request.destinationNodeId, day, draft) { guideOrigin != null && request.destinationNodeId !in navigator.publicNodes && venue.admissions.any { day in it.days } &&
        draft?.containsLocation(navigator, guideOrigin) == false }
    val ticketGate = tour.admission(venue, day)?.nodeId.takeIf { requiresGate }
    val planKey = request to ticketGate
    val planned by produceState<Pair<Pair<GuideSession, String?>, GuidePlan>?>(null, planKey, draft, tourActive, navigating) {
        if (tourActive || !navigating) return@produceState
        value = withContext(Dispatchers.Default) { planKey to runCatching {
            if (draft == null) GuidePlan(error = UiText(R.string.text_this_build_has_no_location_provider_configured))
            else if (requiresGate && request.currentOrigin == null && ticketGate == null) GuidePlan(error = UiText(R.string.admission_choose))
            else if (guideOrigin != null && request.destinationNodeId.isNotEmpty()) {
                val target = request.destinationId.takeIf { it in venue.byId } ?: request.destinationNodeId
                GuidePlan(draft.fromLocation(navigator, guideOrigin, target, request.day, ticketGate))
            } else navigator.plan(venue, request).let { result -> result.route?.let { GuidePlan(draft.complete(it)) } ?: result }
        }.getOrElse { GuidePlan(error = (it as? UiException)?.text ?: UiText(R.string.text_unable_to_plan_this_route_try_another_start)) } }
    }
    val legIndex = preparedTour?.index(guide.destinationId) ?: -1
    val tourLeg = preparedTour?.legs?.getOrNull(legIndex)
    val plan = if (tourActive) GuidePlan(tourLeg?.route, (previewResult?.exceptionOrNull() as? UiException)?.text)
        else planned?.takeIf { it.first == planKey }?.second ?: GuidePlan()
    val route = plan.route
    val tracked = if (tourActive) tourLeg else remember(route) { route?.let(::TrackedRoute) }
    val live = guide.stage in setOf(GuideStage.GUIDING, GuideStage.ARRIVED)
    val transferAtPosition = if (guide.stage == GuideStage.GUIDING) tracked?.nearbyTransfer(navigation.progress) else null
    val completedMetres = preparedTour?.completedBefore(guide.destinationId) ?: 0.0
    val deviceHeading = rememberDeviceHeading(startReading?.point ?: navigation.progress.point, active && (live || startReading != null || position.mode == PositionMode.LANDMARKS))
    val viewport = remember { ArViewport() }
    var immersive by remember { mutableStateOf(false) }
    fun enterCamera() {
        if (position.mode != PositionMode.LANDMARKS) {
            if (live && fix != null) position.anchor(fix.point, fix.level)
            else position.select(PositionMode.LANDMARKS)
        }
        immersive = true
    }
    val arPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) enterCamera() else {
            verifyingOrigin = false
            searchNotice = strings[R.string.pos_permission]
        }
    }
    fun openAr() {
        if (context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            enterCamera()
        else arPermission.launch(android.Manifest.permission.CAMERA)
    }
    LandmarkPosition(position, active, deviceHeading, viewport)
    LaunchedEffect(active) { if (!active) { immersive = false; verifyingOrigin = false } }
    SideEffect { viewport.target = if (live && immersive) tracked?.arTarget(navigation.progress) else null }
    val cameraPoint = if (live && navigation.follow) startReading?.point
        else camera.takeIf { it.size == 4 }?.let { PlanPoint(it[1], it[0]) }
    val building = indoor.focused(cameraPoint, camera.getOrNull(2) ?: 14.0)
    val viewedLevel = indoor.level(building, manualBuilding, manualLevel, if (live) navigation.progress.level else fix?.level ?: position.floor)
    val overlayRoute = route
    val overlay = remember(overlayRoute, tourRoute, tracked, guide.stage, previewStep, navigation, deviceHeading, viewedLevel, tourActive, completedMetres, fix != null) {
        if (guide.stage == GuideStage.BROWSE) tourRoute?.let { GuideOverlay(it, tracking = trackedTour, viewedLevel = viewedLevel) }
        else if (overlayRoute == null || guide.stage == GuideStage.ORIGIN) null
        else GuideOverlay(overlayRoute, if (guide.stage == GuideStage.PREVIEW) previewStep else null, tracked,
            if (live && fix != null && navigation.progress.lastTime >= 0) navigation.progress else null, live && navigation.follow, deviceHeading, viewedLevel,
            displayPath = if (tourActive) trackedTour else null,
            displayMetres = if (tourActive && live) {
                if (guide.stage == GuideStage.ARRIVED) trackedTour?.length ?: completedMetres + navigation.progress.metres
                else completedMetres + navigation.progress.metres
            } else navigation.progress.metres.takeIf { live }, guiding = live, previousTrail = if (live) navigation.previousTrail else emptyList())
    }
    val origins = remember(venue, navigator) { navigator.nodes.filter { node -> venue.halls.none { it.id == node.placeId && it.closed } } }
    val clues by produceState(emptyList<MapClue>(), venue, resolvedProfiles) { value = withContext(Dispatchers.Default) { MapMatching.clues(resolvedProfiles, venue) } }
    val today = remember(clues, day) { clues.filter { it.day == null || it.day == day }.filter { day in venue.byId.getValue(it.tableId).days } }
    val highlighted = remember(today) { today.map { it.tableId }.toSet() }
    val people by produceState(emptyList<CluePerson>(), venue, resolvedProfiles, day, query) {
        value = withContext(Dispatchers.Default) { cluePeople(resolvedProfiles, venue, day, query) }
    }
    fun withLabels(value: TourPlan): TourPlan = value.copy(stops = value.stops.map { stop ->
        if (tour.stops.any { it.tableId == stop.tableId }) stop else {
            val label = cluePriorities["booth:${stop.tableId}"] ?: today.filter { it.tableId == stop.tableId }.mapNotNull { cluePriorities[it.profile.account.key] }.minByOrNull { it.ordinal }
            if (label == null) stop else stop.copy(priority = label)
        }
    })
    val labelPerson: (AccountProfile, VisitPriority) -> Unit = { profile, priority ->
        cluePriorities = cluePriorities + (profile.account.key to priority)
        val ids = today.filter { it.profile.account.key == profile.account.key }.map { it.tableId }.toSet()
        cluePriorities = cluePriorities + ids.associate { "booth:$it" to priority }
        updateTour(tour.copy(stops = tour.stops.map { if (it.tableId in ids) it.copy(priority = priority) else it }))
    }

    fun labelBooth(id: String, priority: VisitPriority) {
        cluePriorities = cluePriorities + ("booth:$id" to priority)
        updateTour(tour.priority(id, priority))
    }
    val results by produceState(emptyList<VenueTable>(), venue, query, day, today, people) {
        value = withContext(Dispatchers.Default) {
            matchingBooths(venue, query, day, today, people)
        }
    }
    val placeResults = remember(venue, query) {
        val needle = placeSearchKey(query)
        if (needle.isBlank()) emptyList() else venue.places.filter { it.matchesPlaceQuery(needle) }.take(10)
    }
    fun command(target: String) { commandTarget = target; commandSerial++ }
    if (immersive && active) {
        val cameraOnly = position.mode != PositionMode.LANDMARKS
        ArNavigationView(viewport, tracked.takeIf { live && navigation.progress.lastTime >= 0 }, navigation.progress,
            position.message ?: R.string.pos_scan_hint.takeIf { fix == null }, cameraOnly,
            matchSigns = { signCandidates(it, origins, venue, day) },
            onLocated = { node ->
                searchNotice = strings[R.string.pos_aligned, node.caption]
                val floor = node.level
                if (cameraOnly) {
                    position.floor = floor
                    position.observation = NavigationFix(node.point, floor, 0.0, android.os.SystemClock.elapsedRealtime())
                } else position.useSign(node)
                if (verifyingOrigin) confirmedStart = TourLocation(node.point, floor)
                verifyingOrigin = false
                manualLevel = floor
                manualBuilding = indoor.focused(node.point, 19.0)?.id
                command("device-location")
            }, onClose = {
                immersive = false
                verifyingOrigin = false
                if (!cameraOnly && position.fix == null && position.observation == null) position.select(PositionMode.DEVICE)
            })
    }
    fun closeDetails() {
        selected = null
        selectedAreaId = null
        atAddressRoot = false
    }
    fun openAddressRoot() {
        closeDetails()
        atAddressRoot = true
        drawerRequest++
        focus.clearFocus()
        keyboard?.hide()
    }
    fun select(id: String) {
        atAddressRoot = false
        returnGroupId = selectedGroup?.id
        if (live) navigation = navigation.copy(follow = false)
        val table = venue.byId[id]
        manualLevel = table?.level
        manualBuilding = table?.let { indoor.focused(it.center, 20.0)?.id }
        drawerRequest++; drawerTab = "search"; selected = id; selectedAreaId = null; focus.clearFocus(); keyboard?.hide(); command(id) }
    fun inspectArea(id: String, group: AddressGroup?) {
        atAddressRoot = false
        browsingGroup = group != null
        val place = venue.placesById[if (group != null) group.placeId else id]
        val members = group?.let(venue.addressTree::members).orEmpty().filter { day in it.days }
        val member = if (place == null) members.firstOrNull { it.level == viewedLevel } ?: members.firstOrNull() else null
        val anchor = place?.point ?: member?.center
        manualLevel = member?.level ?: place?.level
        manualBuilding = anchor?.let { indoor.focused(it, 20.0)?.id }
        if (live) navigation = navigation.copy(follow = false)
        drawerRequest++; drawerTab = "search"; selected = null; selectedAreaId = id; focus.clearFocus(); keyboard?.hide(); command(id)
    }
    fun selectGroup(group: AddressGroup) = inspectArea(group.id, group)
    fun selectPlace(id: String) {
        val group = venue.addressTree.byPlace[id]
        if (group != null) selectGroup(group) else inspectArea(id, null)
    }
    fun beginGuide(id: String) {
        startPositioning()
        tourActive = false; drawerTab = "tour"
        val target = navigator.targets(venue, id).singleOrNull()?.id
        guide = guide.begin(id, day, target).copy(originId = tour.admission(venue, day)?.nodeId ?: selectedOrigin,
            stage = if (target != null) GuideStage.PREVIEW else GuideStage.ORIGIN)
        navigation = NavigationState(); previewStep = null; manualLevel = null; manualBuilding = null
        query = ""; focus.clearFocus(); keyboard?.hide(); command("guide-route")
    }
    fun finishGuide() {
        drawerPageState.removeState("tour:navigation")
        val target = guide.destinationId
        drawerTab = if (tourActive) "tour" else "search"
        guide = GuideSession(); tourActive = false; endingGuide = false; previewStep = null
        camera = emptyList()
        command(target)
    }
    fun guideBack() {
        if (activeDrawerTab != "tour") { drawerTab = "tour"; return }
        when (guide.stage) {
            GuideStage.GUIDING -> endingGuide = true
            GuideStage.PREVIEW -> { guide = guide.copy(stage = GuideStage.ORIGIN); previewStep = null }
            GuideStage.ORIGIN -> finishGuide()
            GuideStage.ARRIVED -> finishGuide()
            GuideStage.BROWSE -> onBack()
        }
    }
    fun restartNavigation() {
        tracked?.let { navigation = NavigationState(progress = it.initial()) }
        guide = guide.copy(stage = GuideStage.GUIDING); manualLevel = null; manualBuilding = null; command("guide-location")
    }
    BackHandler(active && navigating) { guideBack() }
    LaunchedEffect(plan.error) {
        if (live && plan.error != null) guide = guide.copy(stage = GuideStage.ORIGIN)
    }
    LaunchedEffect(route) {
        if (route != null && guide.stage == GuideStage.PREVIEW && !tourActive) command("guide-route")
    }
    fun startTourStop() {
        val first = preparedTour?.legs?.firstOrNull() ?: return
        // Freeze the same geometry already shown in the preview. Labels and visited toggles
        // do not replan an active session; starting again picks up the edited itinerary.
        sessionLocation = previewLocation?.encode().orEmpty()
        sessionPlan = previewRequest.encode()
        tour = tour.copy(resumeId = null)
        guide = GuideSession().begin(first.route.destination.id, day, first.route.destination.id)
            .chooseOrigin(first.route.origin.id).copy(stage = GuideStage.GUIDING)
        navigation = NavigationState(progress = first.initial())
        tourActive = true; drawerTab = "tour"; closeDetails()
        previewStep = null; manualLevel = null; manualBuilding = null
        query = ""; focus.clearFocus(); keyboard?.hide(); command("guide-location")
    }
    LaunchedEffect(confirmedStart, preparedTour, planned, previewResult) {
        val start = confirmedStart ?: return@LaunchedEffect
        if (guide.stage == GuideStage.BROWSE && preparedTour != null && previewLocation == start) {
            startTourStop()
        } else if (guide.stage == GuideStage.PREVIEW && route != null && originSession.currentOrigin == start) {
            guide = originSession.start(plan)
            restartNavigation()
        }
        if (tourActive || guide.stage == GuideStage.GUIDING || plan.error != null || previewResult?.isFailure == true)
            confirmedStart = null
    }
    fun arrive() {
        if (tourActive) {
            val arrived = guide.destinationId
            tour = tour.arrive(arrived)
            val next = preparedTour?.legs?.getOrNull(legIndex + 1)
            if (next != null) {
                navigation = navigation.copy(progress = next.initial())
                guide = guide.copy(destinationId = next.route.destination.id, destinationNodeId = "", originId = arrived)
            } else guide = guide.copy(stage = GuideStage.ARRIVED)
        } else guide = guide.copy(stage = GuideStage.ARRIVED)
    }
    val guiding = active && guide.stage == GuideStage.GUIDING && !endingGuide && !info && selectedTransfer == null
    var lastReplan by remember(guide.destinationId) { mutableLongStateOf(-1L) }
    val latestFix by rememberUpdatedState(fix)
    val admission = tour.admission(venue, day)?.nodeId
    LaunchedEffect(guiding, tracked, guide.destinationId, admission) {
        if (!guiding || tracked == null || draft == null) return@LaunchedEffect
        snapshotFlow { latestFix }.collect { fix ->
            if (fix == null) return@collect
            val progress = tracked.update(navigation.progress, fix)
            navigation = navigation.copy(progress = progress)
            if (progress.arrived) {
                arrive()
                return@collect
            }
            if (progress.lastTime != fix.timeMillis || (!progress.offRoute && !progress.seekingWalkway) ||
                (lastReplan >= 0 && fix.timeMillis - lastReplan < 8_000)) return@collect
            val here = TourLocation(fix.point, fix.level)
            if (progress.seekingWalkway) {
                if (here.point.distanceTo(tracked.route.origin.point) < 10 ||
                    draft.outdoor?.join(here, maxDistance = 10.0) == null) return@collect
            }
            val destination = guide.destinationId.takeIf { it in venue.byId } ?: guide.destinationNodeId
            lastReplan = fix.timeMillis
            val replacement = withContext(Dispatchers.Default) {
                runCatching { TrackedRoute(draft.fromLocation(navigator, here, destination, day, admission)) }.getOrNull()
            } ?: return@collect
            val nextProgress = replacement.update(replacement.initial(), fix)
            val walked = tracked.highlight.traces(progress.metres).filterNot { it.active }
            val lastMatched = walked.lastOrNull()
            val firstSegment = replacement.segments.firstOrNull()
            val bridge = if (lastMatched != null && firstSegment != null && !firstSegment.floorChange && !progress.seekingWalkway) {
                withContext(Dispatchers.Default) {
                    draft.trailBetween(TourLocation(lastMatched.b, lastMatched.level), TourLocation(firstSegment.a, firstSegment.level))
                }
            } else null
            navigation = navigation.copy(progress = nextProgress,
                previousTrail = navigation.previousTrail + tracked.highlight.strokes(walked) + listOfNotNull(bridge))
            if (tourActive) {
                navigation = navigation.copy(legOrigins = navigation.legOrigins + (destination to here))
            } else {
                guide = guide.copy(originId = "current-location", currentOrigin = here)
            }
        }
    }
    val requestLocation = position.mode == PositionMode.OFF && fix == null
    val startHint = when {
        walkingLocation != null || requestLocation || verifyOrigin -> null
        here != null -> strings[R.string.nav_outside_coverage]
        else -> strings[position.message ?: R.string.pos_wait]
    }
    fun readyToStart(): Boolean {
        if (requestLocation) startPositioning()
        if (verifyOrigin) {
            verifyingOrigin = true
            openAr()
        }
        return walkingLocation != null
    }
    LaunchedEffect(tourRoute) { if (tourRoute != null && !navigating && drawerTab == "tour") command("guide-route") }
    val table = selected?.let(venue.byId::get)
    val inspectingDetails = activeDrawerTab == "search" &&
        (editingAccount != null || selected != null || selectedAreaId != null || atAddressRoot)
    Scaffold { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
            val landscape = maxWidth >= 600.dp && maxWidth > maxHeight
                val detail: @Composable () -> Unit = {
                    table?.let { selectedTable -> BoothDetails(venue, selectedTable,
                        today.filter { it.tableId == selectedTable.id },
                        tour.stops.find { it.tableId == selectedTable.id }?.priority ?: cluePriorities["booth:${selectedTable.id}"],
                        { labelBooth(selectedTable.id, it) }, onOpenProfile,
                        ::select,
                        if (navigating) null else ({ beginGuide(selectedTable.id) }), onEdit = { editingAccount = it.account.key }) }
                    if (selectedGroup != null || atAddressRoot) {
                        AddressChildren(venue, selectedGroup?.id, day, ::selectGroup, ::select)
                    }
                    placeId?.let(venue.placesById::get)?.let { place ->
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (selectedGroup == null) Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(place.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("selected-place"))
                                    Text(place.level, style = MaterialTheme.typography.labelSmall)
                                }
                                AppIconButton(::closeDetails) { AppIcon(AppIcon.X, strings[R.string.text_close_details]) }
                            }
                            Text(place.note, style = MaterialTheme.typography.bodySmall)
                            if (!navigating && navigator.targets(venue, place.id).isNotEmpty() && venue.halls.none { it.id == place.id && it.closed }) {
                                AppButton({ beginGuide(place.id) }, Modifier.fillMaxWidth().testTag("map-navigate")) { IconLabel(AppIcon.Route, strings[R.string.text_directions]) }
                            }
                        }
                    }
                }
                val map: @Composable (Modifier, Dp, Dp, Boolean) -> Unit = { modifier, bottomCover, leftCover, expanded ->
                    BoxWithConstraints(modifier) {
                        val shortMap = maxHeight - bottomCover < 260.dp
                        key(renderKey) {
                            NativeVenueMap(venue, day, highlighted, selected, placeId, showConnections && !navigating, CameraCommand(commandSerial, commandTarget, selectedGroup?.takeIf { it.id == commandTarget }, manualLevel), camera,
                                { camera = it }, ::select, ::selectPlace,
                                { ready = true }, { renderError = it }, Modifier.fillMaxSize().testTag("venue-map")
                                    .semantics { stateDescription = if (ready) strings[R.string.text_map_ready] else strings[R.string.text_loading_map] }, overlay,
                                { navigation = navigation.copy(follow = false) }, indoor, building, viewedLevel ?: if (live) navigation.progress.level else null,
                                { selectedTransfer = it }, bottomCover, leftCover, if (navigating && !tourActive) emptyList() else tour.stops, followedClues = today, deviceFix = fix, measurement = position.measurement, deviceHeading = deviceHeading,
                                selectedGroup = selectedGroup, onGroup = ::selectGroup, outdoorStyle = outdoorStyle,
                                onAr = if (live && !navigation.progress.arrived || position.needsCalibration || position.mode == PositionMode.LANDMARKS) ::openAr else null)
                        }
                        val guidanceModifier = Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            .padding(start = leftCover + 12.dp, end = 64.dp, top = 12.dp)
                        if (live && tracked != null && (startReading != null || navigation.progress.lastTime >= 0 || navigation.progress.arrived)) NavigationManeuver(tracked, navigation.progress,
                            guidanceModifier, compact = landscape || activeDrawerTab != "tour", positionHint = position.message?.takeUnless { position.needsCalibration || navigation.progress.arrived }?.let { strings[it] })
                        renderError?.let { error -> Surface(Modifier.align(Alignment.Center), shape = MaterialTheme.shapes.medium) {
                            Column(Modifier.padding(16.dp)) { Text(error); AppTextButton({ renderError = null; ready = false; renderKey++ }) { Text(strings[R.string.text_retry_map]) } }
                        } }
                        if (!expanded && building != null && viewedLevel != null) {
                            FloorPicker(building, viewedLevel, { level ->
                                manualBuilding = building.id; manualLevel = level
                                if (!live && position.mode != PositionMode.LANDMARKS) position.floor = level
                                if (live) navigation = navigation.copy(follow = false)
                            }, modifier = Modifier.align(Alignment.BottomStart)
                                .padding(start = leftCover + 12.dp, end = if (live) 72.dp else 12.dp, bottom = bottomCover + 12.dp),
                                horizontal = shortMap)
                        }
                        if (live) {
                            FilledIconButton(shape = MaterialTheme.shapes.medium, onClick = { navigation = navigation.copy(follow = true); manualLevel = null; manualBuilding = null; command("guide-location") },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = if (navigation.follow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    contentColor = if (navigation.follow) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = bottomCover + 12.dp)
                                    .size(48.dp).testTag("navigation-recenter").semantics { stateDescription = if (navigation.follow) strings[R.string.text_following_location] else strings[R.string.text_not_following] }) {
                                AppIcon(AppIcon.LocateFixed, strings[R.string.text_recenter_on_location])
                            }
                        }
                    }
                }
                val navigationPanel: @Composable (Modifier, Boolean) -> Unit = { modifier, expanded ->
                    if (live && tracked != null && tourActive) TourNavigationPanel(tracked, navigation, guide.stage == GuideStage.ARRIVED,
                        tour, (preparedTour?.legs?.size ?: 0) - legIndex, today, venue,
                        { if (guide.stage == GuideStage.ARRIVED) finishGuide() else endingGuide = true }, ::updateTour,
                        ::select, modifier, collapsed = !expanded)
                    else if (live && tracked != null) LiveNavigationPanel(tracked, navigation, guide.stage == GuideStage.ARRIVED,
                        { if (guide.stage == GuideStage.ARRIVED) finishGuide() else endingGuide = true }, modifier)
                    else NavigationPanel(originSession, venue.byId[guide.destinationId]?.label ?: venue.placesById[guide.destinationId]?.name.orEmpty(),
                        navigator.targets(venue, guide.destinationId), origins, plan, previewStep, modifier,
                        onSession = {
                            if (walkingLocation == null && it.originId != guide.originId) selectedOrigin = it.originId
                            guide = if (walkingLocation == null) it else guide.copy(destinationNodeId = it.destinationNodeId)
                            focus.clearFocus(); keyboard?.hide()
                        }, onBack = ::guideBack,
                        onPreview = { guide = guide.preview(plan); previewStep = null; command("guide-route") },
                        onStart = {
                            if (readyToStart() && route != null) {
                                guide = originSession.start(plan)
                                restartNavigation()
                            }
                        },
                        onInspect = { index -> previewStep = index; command(if (index == null) "guide-route" else "guide-step") },
                        startHint = startHint, verifyOrigin = verifyOrigin,
                        admissionPicker = if (walkingLocation == null && requiresGate && !tourActive) ({
                            TourStartPoint(tour, venue, day, false, false) {
                                updateTour(it)
                                guide = guide.chooseOrigin(it.entryId)
                            }
                        }) else null,
                        fixedOrigin = if (tourActive) tourLeg?.route?.origin?.caption?.let(strings::resolve) else walkingLocation?.let { strings[R.string.text_current_location] })
                }

            MapDrawerLayout(
                active = active,
                live = live && activeDrawerTab == "tour", tourNavigation = live && tourActive,
                inspecting = inspectingDetails,
                expandKey = if (live && activeDrawerTab == "tour") "navigation-live" else if (navigating && activeDrawerTab == "tour") "navigation-${guide.stage}" else if (drawerRequest == 0 && initialAddress == null) "" else "$drawerTab:$selected:$selectedAreaId:$drawerRequest",
                actionHeight = (if (transferAtPosition != null) 48.dp else 0.dp),
                header = { compact ->
                    if (transferAtPosition != null) AppTextButton({
                        val crossing = transferAtPosition
                        position.select(PositionMode.DEVICE)
                        position.floor = crossing.endLevel
                        val arrival = NavigationFix(crossing.b, crossing.endLevel, 0.0, android.os.SystemClock.elapsedRealtime())
                        position.observation = arrival
                        val atDestination = crossing == tracked?.segments?.lastOrNull()
                        navigation = navigation.copy(progress = navigation.progress.copy(metres = crossing.end,
                            level = crossing.endLevel, step = crossing.step, point = crossing.b, offRouteSamples = 0,
                            lastTime = arrival.timeMillis, arrived = atDestination))
                        manualLevel = null; manualBuilding = null
                        if (atDestination) arrive()
                    }, Modifier.fillMaxWidth().height(48.dp).testTag("confirm-transfer-floor")) {
                        IconLabel(AppIcon.ArrowUpDown, strings[R.string.pos_reached_floor, transferAtPosition.endLevel])
                    }
                    if (!compact) MapDrawerTabs(activeDrawerTab) { id ->
                        if (id == "search") { closeDetails(); editingAccount = null }
                        drawerTab = id; drawerRequest++
                        focus.clearFocus(); keyboard?.hide()

                    }

                },
                map = { bottom, left, expanded ->
                    Box(Modifier.fillMaxSize()) {
                        map(Modifier.fillMaxSize(), bottom, left, expanded)
                        Row(Modifier.align(Alignment.TopStart).padding(start = left + 12.dp, top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!navigating) Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp) {
                            AppIconButton(onSettings, Modifier.testTag("app-settings")) { AppIcon(AppIcon.Settings, strings[R.string.text_settings]) }
                        }
                        if (!navigating) MapOptions(venue, day, showConnections,
                            { day = it; closeDetails() },
                            { id -> command(id) }, { showConnections = !showConnections }, { info = true },
                            Modifier.testTag("map-event"), enabled = !sorting)
                        }

                    }
                },
                content = { panelModifier, expanded ->
                    Crossfade(activeDrawerTab, modifier = panelModifier, animationSpec = tween(160), label = "drawer-page") { tab ->
                    val modifier = Modifier.fillMaxSize()
                    drawerPageState.SaveableStateProvider("$tab:${if (navigating && tab == "tour") "navigation" else "browse"}") {
                    when (tab) {
                        "tour" -> if (navigating) navigationPanel(modifier, expanded) else TourPanel(tour, day, venue, origins, today, sorting, tourError ?: (previewResult?.exceptionOrNull() as? UiException)?.text?.let(strings::resolve),
                            trackedTour?.remaining(),
                            ::updateTour,
                            { includeUndated ->
                                val candidates = tourCandidates(today, day, includeUndated)
                                val next = candidates.fold(tour) { value, id -> value.add(id) }
                                if (tour.stops.isEmpty()) sortTour(withLabels(next))
                            }, ::select, { if (readyToStart()) startTourStop() }, { drawerTab = "following" }, modifier,
                            fromCurrent = walkingLocation != null, startHint = startHint, verifyOrigin = verifyOrigin, canUndo = history.canUndo, canRedo = history.canRedo,
                            onUndo = { val result = history.value.undo(tour); tour = result.first; history.value = result.second },
                            onRedo = { val result = history.value.redo(tour); tour = result.first; history.value = result.second },
                            onDragStart = { dragStart = tour.stops },
                            onDragEnd = { dragStart?.let { history.value = history.value.record(it, tour.stops) }; dragStart = null },
                            canStartPosition = requestLocation, hasFollowing = profiles.isNotEmpty(),
                            onBrowseBooths = { closeDetails(); query = ""; searchOpen = false; drawerTab = "search"; drawerRequest++ })
                        "following" -> Box(modifier) {
                            if (followingContent != null) followingContent()
                            else AppTextButton(onBack) { Text(strings[R.string.text_open_following_list]) }
                        }
                        else -> BoxWithConstraints(modifier) {
                            val compactSearch = maxHeight < 240.dp
                            val editProfile = resolvedProfiles.find { it.account.key == editingAccount }
                            Column(Modifier.fillMaxSize()) {
                                when {
                                    editProfile != null -> BoothLocationEditor(editProfile, venue, day, locations[editProfile.account.key],
                                        { editingAccount = null; focus.clearFocus(); keyboard?.hide() }, { location ->
                                            locations = if (location == null) locations - editProfile.account.key else locations + (editProfile.account.key to location)
                                            editingAccount = null; closeDetails()
                                            focus.clearFocus(); keyboard?.hide()
                                        }, Modifier.weight(1f))
                                    table == null && selectedAreaId == null && !atAddressRoot -> {
                                        BoothSearchHeader(venue, day, people.size, query, searchOpen,
                                            { searchOpen = !searchOpen; drawerRequest++; focus.clearFocus(); keyboard?.hide() },
                                            { query = it; searchNotice = null }, compactSearch)
                                        MapSearchPanel(venue, query, people, results, placeResults, today, tour, cluePriorities,
                                            labelPerson, ::select, ::selectPlace, onOpenProfile, Modifier.weight(1f),
                                            onEdit = { editingAccount = it.account.key }, list = boothList, showBrowseAddresses = searchOpen,
                                            day = day, onGroup = ::selectGroup, onBrowseAddresses = ::openAddressRoot)
                                    }
                                    else -> {
                                        if (atAddressRoot || selectedGroup != null || table != null) {
                                            AddressPathBar(venue, selectedGroup ?: venue.addressTree.byId[table?.addressParentId], table,
                                                ::openAddressRoot, ::selectGroup, ::closeDetails)
                                        }
                                        key(selected, selectedAreaId, atAddressRoot) {
                                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                                if (navigating) AppTextButton({ drawerTab = "tour" }, Modifier.testTag("booth-return-navigation")) { IconLabel(AppIcon.ChevronLeft, strings[R.string.text_back_to_tour_stops]) }
                                                detail()
                                                table?.let { target ->
                                                    AppButton({ updateTour(withLabels(tour.add(target.id))); drawerTab = "tour" }, Modifier.fillMaxWidth().padding(16.dp).testTag("tour-add-selected")) {
                                                        Text(if (tour.stops.any { it.tableId == target.id }) strings[R.string.text_in_your_route_view] else strings[R.string.text_add_to_tour_route])
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                    }
                })
        }
    }
    // Details consume Back before the drawer collapses. List state lives above both screens.
    BackHandler(active && inspectingDetails) {
        if (editingAccount != null) { editingAccount = null; focus.clearFocus(); keyboard?.hide() }
        else {
            val parent = if (table != null) returnGroupId else selectedGroup?.parentId
            val group = venue.addressTree.byId[parent]
            if (group != null) selectGroup(group) else closeDetails()
        }
    }
    selectedTransfer?.let { id -> indoor.transfers.find { it.id == id } }?.let { transfer ->
        FloorTransferDialog(transfer) { selectedTransfer = null }
    }
    if (info) VenueInfoDialog(venue) { info = false }
    if (endingGuide) EndNavigationDialog(::finishGuide) { endingGuide = false }
}
