package app.gooz.android.map

import app.gooz.android.data.VisitPriority
import app.gooz.android.data.TourStop
import app.gooz.android.data.TourPlan

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.ui.AppIconButton
import app.gooz.android.ui.AppTextButton
import app.gooz.android.ui.AppButton
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.normalizeText
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.IconLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.Dp

private val guideSaver = Saver<GuideSession, String>(save = { it.encode() }, restore = { GuideSession.decode(it) })

@Composable
internal fun VenueMapScreen(profiles: List<AccountProfile>, initialAddress: String?, initialDay: Int?, onBack: () -> Unit, onOpenProfile: (AccountProfile) -> Unit, followingContent: (@Composable () -> Unit)? = null, onSettings: () -> Unit = {}, packageKey: String = "c108", preloaded: StartupMap? = null, active: Boolean = true) {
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
        app.gooz.android.ui.LaunchSurface(loaded != null, { retry++ }, onSettings)
    } else key(packageKey) { VenueMapContent(venue.map, venue.navigator, venue.draft, venue.indoor, profiles, initialAddress, initialDay, onBack, onOpenProfile, followingContent, onSettings, active) }
    }
}

@Composable
private fun VenueMapContent(venue: VenueMap, navigator: VenueNavigator, draft: DebugRouteGeometry?, indoor: IndoorCatalog, profiles: List<AccountProfile>, initialAddress: String?, initialDay: Int?, onBack: () -> Unit, onOpenProfile: (AccountProfile) -> Unit, followingContent: (@Composable () -> Unit)? = null, onSettings: () -> Unit = {}, active: Boolean = true) {
    val strings = rememberStrings()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val uri = LocalUriHandler.current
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
    var selectedPlace by rememberSaveable { mutableStateOf<String?>(null) }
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
    var mockOrigin by rememberSaveable { mutableStateOf(navigator.nodes.firstOrNull()?.id.orEmpty()) }
    var previewStep by rememberSaveable { mutableStateOf<Int?>(null) }
    var endingGuide by rememberSaveable { mutableStateOf(false) }
    var manualBuilding by rememberSaveable { mutableStateOf<String?>(null) }
    var manualLevel by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTransfer by rememberSaveable { mutableStateOf<String?>(null) }
    val playbackState = rememberNavigationPlayback()
    val navigationState = rememberSaveableStateHolder()
    var playback by playbackState
    var drawerRequest by rememberSaveable { mutableIntStateOf(0) }
    var drawerTab by rememberSaveable { mutableStateOf(if (initialAddress == null) "tour" else "search") }
    val activeDrawerTab = drawerTab
    var tour by rememberTourState(venue.event, day)
    var history by rememberTourHistory(venue.event, day)
    var editingAccount by rememberSaveable { mutableStateOf<String?>(null) }
    var locations by rememberBoothLocations(venue.event)
    val resolvedProfiles by produceState(profiles, profiles, venue, locations) {
        value = withContext(Dispatchers.Default) { venueProfiles(profiles, venue, locations) }
    }
    var cluePriorities by rememberCluePriorities(venue.event, day)


    var dragStart by remember(day) { mutableStateOf<List<TourStop>?>(null) }
    var savedLocation by rememberSaveable { mutableStateOf("") }
    val location = LocalTourLocation.current ?: TourLocation.decode(savedLocation)
    val inVenueLocation = remember(location, draft, navigator) { location?.takeIf { draft?.containsLocation(navigator, it) == true } }
    val tourPlanner = remember(draft) { draft?.let { TourPlanner(venue, navigator, it) } }
    val scope = rememberCoroutineScope()
    var sorting by remember { mutableStateOf(false) }
    var tourError by remember { mutableStateOf<String?>(null) }
    var tourActive by rememberSaveable { mutableStateOf(false) }
    var sessionPlan by rememberSaveable { mutableStateOf("") }
    var sessionLocation by rememberSaveable { mutableStateOf("") }
    val previewLocation = if (tourActive) TourLocation.decode(sessionLocation) else inVenueLocation
    val previewRequest = remember(tour.entryId, tour.admissionId, tour.stops, sessionPlan, tourActive, day) {
        if (tourActive) TourPlan.decode(sessionPlan) else
            tour.copy(stops = tour.pending.map { it.copy(priority = VisitPriority.NORMAL) }, resumeId = null)
    }
    val tourPreview by produceState<Triple<Pair<TourPlan, TourLocation?>, Int, Result<PreparedTour?>>?>(null, previewRequest, previewLocation, day, tourPlanner) {
        value = withContext(Dispatchers.Default) { Triple(previewRequest to previewLocation, day, runCatching { if (tourActive || previewLocation != null || previewRequest.admission(venue, day) != null) tourPlanner?.prepare(previewRequest, day, previewLocation) else null }) }
    }
    val previewResult = tourPreview?.takeIf { it.first == (previewRequest to previewLocation) && it.second == day }?.third
    val preparedTour = previewResult?.getOrNull()
    val trackedTour = preparedTour?.path
    val tourRoute = trackedTour?.route
    fun updateTour(value: TourPlan) {
        if (sorting) return
        if (dragStart == null) history = history.record(tour.stops, value.stops)
        tour = value; tourError = null
    }
    fun sortTour(value: TourPlan) {
        if (tourPlanner == null || sorting || (inVenueLocation == null && value.admission(venue, day) == null)) return
        sorting = true; tourError = null
        val original = tour; val requestedDay = day; val requestedLocation = inVenueLocation
        scope.launch {
            val result = withContext(Dispatchers.Default) { runCatching { tourPlanner.order(value.copy(resumeId = null), requestedDay, requestedLocation) } }
            if (day == requestedDay && tour == original && inVenueLocation == requestedLocation) result.onSuccess {
                history = history.record(tour.stops, it.stops); tour = it
            }.onFailure { tourError = (it as? UiException)?.text?.let(strings::resolve) ?: strings[R.string.text_unable_to_plan_this_route_try_another_start] }
            sorting = false
        }
    }
    val navigating = guide.stage != GuideStage.BROWSE
    val request = remember(guide.destinationId, guide.destinationNodeId, guide.originId, guide.day) { guide.copy(stage = GuideStage.ORIGIN) }
    val planned by produceState<Pair<GuideSession, GuidePlan>?>(null, request, draft, tourActive, navigating) {
        if (tourActive || !navigating) return@produceState
        value = withContext(Dispatchers.Default) { request to runCatching {
            if (draft == null) GuidePlan(error = UiText(R.string.text_this_build_has_no_location_provider_configured))
            else navigator.plan(venue, request).let { result -> result.route?.let { GuidePlan(draft.complete(it)) } ?: result }
        }.getOrElse { GuidePlan(error = (it as? UiException)?.text ?: UiText(R.string.text_unable_to_plan_this_route_try_another_start)) } }
    }
    val legIndex = preparedTour?.index(guide.destinationId) ?: -1
    val tourLeg = preparedTour?.legs?.getOrNull(legIndex)
    val plan = if (tourActive) GuidePlan(tourLeg?.route, (previewResult?.exceptionOrNull() as? UiException)?.text)
        else planned?.takeIf { it.first == request }?.second ?: GuidePlan()
    val route = plan.route
    val tracked = if (tourActive) tourLeg else remember(route) { route?.let(::TrackedRoute) }
    val live = guide.stage in setOf(GuideStage.GUIDING, GuideStage.ARRIVED)
    val completedMetres = preparedTour?.completedBefore(guide.destinationId) ?: 0.0
    val deviceHeading = rememberDeviceHeading(playback.progress.point, live)
    val cameraPoint = if (live && playback.follow) playback.progress.point
        else camera.takeIf { it.size == 4 }?.let { PlanPoint(it[1], it[0]) }
    val building = indoor.focused(cameraPoint, camera.getOrNull(2) ?: 14.0)
    val viewedLevel = indoor.level(building, manualBuilding, manualLevel, if (live) playback.progress.level else null)
    val overlayRoute = route
    val overlay = remember(overlayRoute, tourRoute, tracked, guide.stage, previewStep, playback, deviceHeading, viewedLevel, tourActive, completedMetres) {
        if (guide.stage == GuideStage.BROWSE) tourRoute?.let { GuideOverlay(it, tracking = trackedTour, viewedLevel = viewedLevel) }
        else if (overlayRoute == null || guide.stage == GuideStage.ORIGIN) null
        else GuideOverlay(overlayRoute, if (guide.stage == GuideStage.PREVIEW) previewStep else null, tracked,
            if (live) playback.progress else null, live && playback.follow, deviceHeading, viewedLevel,
            displayPath = if (tourActive) trackedTour else null,
            displayMetres = if (tourActive && live) {
                if (guide.stage == GuideStage.ARRIVED) trackedTour?.length ?: completedMetres + playback.progress.metres
                else completedMetres + playback.progress.metres
            } else null)
    }
    val origins = remember(venue, navigator) { navigator.nodes.filter { node -> venue.halls.none { it.id == node.placeId && it.closed } } }
    val clues by produceState(emptyList<MapClue>(), venue, resolvedProfiles) { value = withContext(Dispatchers.Default) { MapMatching.clues(resolvedProfiles, venue) } }
    val today = remember(clues, day) { clues.filter { it.day == null || it.day == day }.filter { day in venue.byId.getValue(it.tableId).days } }
    val highlighted = remember(today) { today.map { it.tableId }.toSet() }
    val people by produceState(emptyList<CluePerson>(), resolvedProfiles, day, query) {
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
    val results by produceState(emptyList<VenueTable>(), query, day, today, people) {
        value = withContext(Dispatchers.Default) {
            if (query.isBlank()) emptyList() else {
                val exactIds = venue.candidates(query, day).map { it.id }.toSet()
                val matches = people.map { it.profile.account.key }.toSet()
                val names = today.filter { it.profile.account.key in matches }.map { it.tableId }.toSet()
                venue.tables.filter { day in it.days && (it.id in exactIds || it.id in names ||
                    (exactIds.isEmpty() && (it.aliases + it.label).any { label -> label.contains(query.trim()) })) }.take(20)
            }
        }
    }
    val placeResults = remember(venue, query) {
        val needle = normalizeText(query).replace(" ", "").replace("東", "东").replace("館", "馆")
        if (needle.isBlank()) emptyList() else venue.places.filter {
            normalizeText("${it.name} ${it.aliases}").replace(" ", "").replace("東", "东").replace("館", "馆").contains(needle)
                || (needle == "车站" && it.kind == "station")
        }.take(10)
    }
    fun command(target: String) { commandTarget = target; commandSerial++ }
    fun select(id: String) {
        if (live) playback = playback.copy(follow = false)
        val table = venue.byId[id]
        manualLevel = table?.level
        manualBuilding = table?.let { indoor.focused(it.center, 20.0)?.id }
        drawerRequest++; drawerTab = "search"; selected = id; selectedPlace = null; focus.clearFocus(); keyboard?.hide(); command(id) }
    fun selectPlace(id: String) {
        if (live) playback = playback.copy(follow = false)
        drawerRequest++; drawerTab = "search"; selected = null; selectedPlace = id; focus.clearFocus(); keyboard?.hide(); command(id) }
    fun beginGuide(id: String) {
        tourActive = false; drawerTab = "tour"
        val target = navigator.targets(venue, id).singleOrNull()?.id
        guide = guide.begin(id, day, target).chooseOrigin(mockOrigin).copy(stage = if (target != null) GuideStage.PREVIEW else GuideStage.ORIGIN)
        playback = NavigationPlayback(); previewStep = null; manualLevel = null; manualBuilding = null
        query = ""; focus.clearFocus(); keyboard?.hide(); command("guide-route")
    }
    fun finishGuide() {
        navigationState.removeState("tour:navigation")
        playback.progress.point?.let { savedLocation = TourLocation(it, playback.progress.level).encode() }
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
    fun restartSimulation() {
        tracked?.let { playback = NavigationPlayback(progress = it.initial(), speed = playback.speed) }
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
        playback = NavigationPlayback(progress = first.initial())
        tourActive = true; drawerTab = "tour"; selected = null; selectedPlace = null
        previewStep = null; manualLevel = null; manualBuilding = null
        query = ""; focus.clearFocus(); keyboard?.hide(); command("guide-location")
    }
    RunNavigationSimulation(tracked, guide.stage == GuideStage.GUIDING && !endingGuide && !info && selectedTransfer == null, playbackState) {
        if (tourActive) {
            val arrived = guide.destinationId
            playback.progress.point?.let { savedLocation = TourLocation(it, playback.progress.level).encode() }
            tour = tour.arrive(arrived)
            val next = preparedTour?.legs?.getOrNull(legIndex + 1)
            if (next != null) {
                playback = playback.copy(distance = 0.0, progress = next.initial())
                guide = guide.copy(destinationId = next.route.destination.id, destinationNodeId = "", originId = arrived)
            } else guide = guide.copy(stage = GuideStage.ARRIVED)
        } else guide = guide.copy(stage = GuideStage.ARRIVED)
    }
    LaunchedEffect(tourRoute) { if (tourRoute != null && !navigating && drawerTab == "tour") command("guide-route") }
    val table = selected?.let(venue.byId::get)
    Scaffold { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
            val landscape = maxWidth >= 600.dp && maxWidth > maxHeight
                val detail: @Composable () -> Unit = {
                    table?.let { selectedTable -> BoothDetails(venue, selectedTable, venue.placesById[selectedTable.routingArea]?.name.orEmpty(),
                        today.filter { it.tableId == selectedTable.id },
                        tour.stops.find { it.tableId == selectedTable.id }?.priority ?: cluePriorities["booth:${selectedTable.id}"],
                        { selected = null },
                        { labelBooth(selectedTable.id, it) }, onOpenProfile,
                        ::select,
                        if (navigating) null else ({ beginGuide(selectedTable.id) }), onEdit = { editingAccount = it.account.key }) }
                    selectedPlace?.let(venue.placesById::get)?.let { place ->
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(place.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("selected-place"))
                                    Text(place.level, style = MaterialTheme.typography.labelSmall)
                                }
                                AppIconButton({ selectedPlace = null }) { AppIcon(AppIcon.X, strings[R.string.text_close_details]) }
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
                            NativeVenueMap(venue, day, highlighted, selected, selectedPlace, showConnections && !navigating, CameraCommand(commandSerial, commandTarget), camera,
                                { camera = it }, ::select, ::selectPlace,
                                { ready = true }, { renderError = it }, Modifier.fillMaxSize().testTag("venue-map")
                                    .semantics { stateDescription = if (ready) strings[R.string.text_map_ready] else strings[R.string.text_loading_map] }, overlay,
                                { playback = playback.copy(follow = false) }, indoor, building, viewedLevel ?: if (live) playback.progress.level else null,
                                { selectedTransfer = it }, bottomCover, leftCover, if (navigating && !tourActive) emptyList() else tour.stops, followedClues = today)
                        }
                        if (live && tracked != null) NavigationManeuver(tracked, playback.progress,
                            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(start = leftCover + 12.dp, end = 64.dp, top = 12.dp), compact = landscape || activeDrawerTab != "tour", heading = deviceHeading)
                        renderError?.let { error -> Surface(Modifier.align(Alignment.Center), shape = MaterialTheme.shapes.medium) {
                            Column(Modifier.padding(16.dp)) { Text(error); AppTextButton({ renderError = null; ready = false; renderKey++ }) { Text(strings[R.string.text_retry_map]) } }
                        } }
                        if (!expanded && building != null && viewedLevel != null) {
                            FloorPicker(building, viewedLevel, { level ->
                                manualBuilding = building.id; manualLevel = level
                                if (live) playback = playback.copy(follow = false)
                            }, modifier = Modifier.align(Alignment.BottomStart)
                                .padding(start = leftCover + 12.dp, end = if (live) 72.dp else 12.dp, bottom = bottomCover + 12.dp),
                                horizontal = shortMap)
                        }
                        if (live) {
                            FilledIconButton(shape = MaterialTheme.shapes.medium, onClick = { playback = playback.copy(follow = true); manualLevel = null; manualBuilding = null; command("guide-location") },
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = if (playback.follow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    contentColor = if (playback.follow) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = bottomCover + 12.dp)
                                    .size(48.dp).testTag("navigation-recenter").semantics { stateDescription = if (playback.follow) strings[R.string.text_following_location] else strings[R.string.text_not_following] }) {
                                AppIcon(AppIcon.LocateFixed, strings[R.string.text_recenter_on_location])
                            }
                        }
                    }
                }
                val navigation: @Composable (Modifier, Boolean) -> Unit = { modifier, expanded ->
                    if (live && tracked != null && tourActive) TourNavigationPanel(tracked, playback, guide.stage == GuideStage.ARRIVED,
                        tour, (preparedTour?.legs?.size ?: 0) - legIndex, today, venue, { playback = it }, ::restartSimulation,
                        { if (guide.stage == GuideStage.ARRIVED) finishGuide() else endingGuide = true }, ::updateTour,
                        ::select, modifier, collapsed = !expanded)
                    else if (live && tracked != null) LiveNavigationPanel(tracked, playback, guide.stage == GuideStage.ARRIVED,
                        { playback = it }, ::restartSimulation, { if (guide.stage == GuideStage.ARRIVED) finishGuide() else endingGuide = true }, modifier)
                    else NavigationPanel(guide, venue.byId[guide.destinationId]?.label ?: venue.placesById[guide.destinationId]?.name.orEmpty(),
                        navigator.targets(venue, guide.destinationId), origins, plan, previewStep, modifier,
                        onSession = { guide = it; mockOrigin = it.originId; focus.clearFocus(); keyboard?.hide() }, onBack = ::guideBack,
                        onPreview = { guide = guide.preview(plan); previewStep = null; command("guide-route") },
                        onStart = { guide = guide.start(plan); restartSimulation() },
                        onInspect = { index -> previewStep = index; command(if (index == null) "guide-route" else "guide-step") },
                        fixedOrigin = if (tourActive) tourLeg?.route?.origin?.caption?.let(strings::resolve) else null)
                }

            MapDrawerLayout(
                active = active,
                live = live && activeDrawerTab == "tour", tourNavigation = live && tourActive,
                inspecting = activeDrawerTab == "search" && (editingAccount != null || selected != null || selectedPlace != null),
                expandKey = if (live && activeDrawerTab == "tour") "navigation-live" else if (navigating && activeDrawerTab == "tour") "navigation-${guide.stage}" else if (drawerRequest == 0 && initialAddress == null) "" else "$drawerTab:$selected:$selectedPlace:$drawerRequest",
                header = { compact ->
                    if (!compact) MapDrawerTabs(activeDrawerTab) { id ->
                        if (id == "search") { selected = null; selectedPlace = null; editingAccount = null }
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
                            { day = it; selected = null; selectedPlace = null },
                            { id -> command(id) }, { showConnections = !showConnections }, { info = true },
                            Modifier.testTag("map-event"), enabled = !sorting)
                        }
                    }
                },
                content = { panelModifier, expanded ->
                    Crossfade(activeDrawerTab, modifier = panelModifier, animationSpec = tween(160), label = "drawer-page") { tab ->
                    val modifier = Modifier.fillMaxSize()
                    navigationState.SaveableStateProvider("$tab:${if (navigating && tab == "tour") "navigation" else "browse"}") {
                    when (tab) {
                        "tour" -> if (navigating) navigation(modifier, expanded) else TourPanel(tour, day, venue, origins, today, sorting, tourError ?: (previewResult?.exceptionOrNull() as? UiException)?.text?.let(strings::resolve),
                            trackedTour?.length,
                            ::updateTour,
                            { includeUndated ->
                                val candidates = tourCandidates(today, day, includeUndated)
                                val next = candidates.fold(tour) { value, id -> value.add(id) }
                                if (tour.stops.isEmpty()) sortTour(withLabels(next))
                            }, ::select, ::startTourStop, { drawerTab = "following" }, modifier,
                            inVenue = inVenueLocation != null, canUndo = history.canUndo, canRedo = history.canRedo,
                            onUndo = { val result = history.undo(tour); tour = result.first; history = result.second },
                            onRedo = { val result = history.redo(tour); tour = result.first; history = result.second },
                            onDragStart = { dragStart = tour.stops },
                            onDragEnd = { dragStart?.let { history = history.record(it, tour.stops) }; dragStart = null },
                            hasFollowing = profiles.isNotEmpty(),
                            onBrowseBooths = { selected = null; selectedPlace = null; query = ""; searchOpen = false; drawerTab = "search"; drawerRequest++ })
                        "following" -> Box(modifier) {
                            if (followingContent != null) followingContent()
                            else AppTextButton(onBack) { Text(strings[R.string.text_open_following_list]) }
                        }
                        else -> BoxWithConstraints(modifier) {
                        val compactSearch = maxHeight < 240.dp
                        Column(Modifier.fillMaxSize()) {
                    val editProfile = resolvedProfiles.find { it.account.key == editingAccount }
                    if (editProfile == null) BoothSearchHeader(venue.title, day, people.size, query, searchOpen,
                        { searchOpen = !searchOpen; drawerRequest++; focus.clearFocus(); keyboard?.hide()
                            if (searchOpen) { selected = null; selectedPlace = null } },
                        { query = it; searchNotice = null; selected = null; selectedPlace = null }, compactSearch)
                    if (editProfile != null) BoothLocationEditor(editProfile, venue, day, locations[editProfile.account.key],
                        { editingAccount = null; focus.clearFocus(); keyboard?.hide() }, { location ->
                            locations = if (location == null) locations - editProfile.account.key else locations + (editProfile.account.key to location)
                            editingAccount = null; selected = null; selectedPlace = null
                            focus.clearFocus(); keyboard?.hide()
                        }, Modifier.weight(1f))
                    else if (table == null && selectedPlace == null) MapSearchPanel(venue, query, people, results, placeResults,
                            today, tour, cluePriorities, labelPerson, ::select, ::selectPlace,
                            onOpenProfile, Modifier.weight(1f), onEdit = { editingAccount = it.account.key }, list = boothList)
                        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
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
                })
        }
    }
    // Details consume Back before the drawer collapses. List state lives above both screens.
    BackHandler(active && activeDrawerTab == "search" && (editingAccount != null || selected != null || selectedPlace != null)) {
        if (editingAccount != null) { editingAccount = null; focus.clearFocus(); keyboard?.hide() }
        else { selected = null; selectedPlace = null }
    }
    selectedTransfer?.let { id -> indoor.transfers.find { it.id == id } }?.let { transfer ->
        AlertDialog(onDismissRequest = { selectedTransfer = null }, title = { Text(strings[R.string.text_floor_change, transfer.name]) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${transfer.level} → ${transfer.targets.joinToString(" / ")}", style = MaterialTheme.typography.titleMedium)
                Text(strings[R.string.text_follow_on_site_signs_for_stairs_escalators_or_lifts_this_marker_s])
            }
        }, confirmButton = { AppTextButton({ selectedTransfer = null }) { Text(strings[R.string.text_got_it]) } })
    }
    if (info) AlertDialog(onDismissRequest = { info = false }, shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp,
        title = { Text(strings[R.string.map_venue_title, venue.title]) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(strings[R.string.map_venue_summary, venue.title, venue.dates.joinToString(" · "), venue.tables.size])
            Text(strings[R.string.map_interaction_hint], style = MaterialTheme.typography.bodySmall)
            Text(strings[R.string.text_this_build_uses_simulated_location_indoor_aisles_and_floor_transf], style = MaterialTheme.typography.bodySmall)
            if (venue.basemap == "tokyo-bigsight-v1") AppTextButton({ uri.openUri("https://www.openstreetmap.org/copyright") }) { Text("© OpenStreetMap contributors · ODbL") }
            AppTextButton({ uri.openUri(venue.sourceUrl) }) { Text(strings[R.string.map_official_source]) }
        }
    }, confirmButton = { AppTextButton({ info = false }) { Text(strings[R.string.text_got_it]) } })
    if (endingGuide) AlertDialog(onDismissRequest = { endingGuide = false },
        shape = MaterialTheme.shapes.large, containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp,
        title = { Text(strings[R.string.text_end_navigation], style = MaterialTheme.typography.titleLarge) },
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(::finishGuide, Modifier.fillMaxWidth().testTag("guide-confirm-end")) { Text(strings[R.string.text_end_navigation_215]) }
                app.gooz.android.ui.AppTonalButton({ endingGuide = false }, Modifier.fillMaxWidth()) { Text(strings[R.string.text_continue_navigation]) }
            }
        })
}

