package app.gooz.android.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gooz.android.R
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.LlmStore
import app.gooz.android.data.Platform
import app.gooz.android.i18n.*
import app.gooz.android.map.VenueMapScreen
import java.time.LocalDate
import kotlinx.coroutines.flow.first

@Composable
internal fun GoozApp(viewModel: FollowingViewModel, startup: Result<app.gooz.android.map.StartupMap?>? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val strings = rememberStrings()
    LaunchedEffect(state.error, state.message) {
        (state.error ?: state.message)?.let { SystemNotice.show(context, strings.resolve(it)) }
        // Keep a failed initial load available to the retry UI; consume ordinary feedback once.
        if (state.ready) viewModel.dismissMessage()
    }
    val mapStore = remember(context) { app.gooz.android.map.MapPackageStore(context) }
    var selection by remember { mutableStateOf(startup?.map { it?.key }) }
    val mapKey = selection?.getOrNull()
    var mapRefresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(mapRefresh) {
        if (mapRefresh == 0 && startup != null) return@LaunchedEffect
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { mapStore.selected()?.key } }
        selection = result
        if (mapRefresh > 0 && result.isSuccess) {
            viewModel.state.first { it.busy == null }
            viewModel.reload(clearError = false)?.join()
        }
    }
    var sendOpen by rememberSaveable { mutableStateOf(false) }
    var settingsStart by rememberSaveable { mutableStateOf<String?>(null) }
    val settingsOpen = settingsStart != null
    val lanPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startLan() else viewModel.reportLanPermissionDenied()
    }
    val receive = {
        if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != PackageManager.PERMISSION_GRANTED) {
            lanPermission.launch("android.permission.ACCESS_LOCAL_NETWORK")
        } else viewModel.startLan()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        if ((context as? Activity)?.isChangingConfigurations != true) viewModel.stopLan()
    }
    DisposableEffect(state.lan != null, sendOpen) {
        val window = (context as? Activity)?.window
        if (state.lan != null || sendOpen) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::prepareImport) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(viewModel::export) }
    val backupExporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { viewModel.export(it, fullBackup = true) }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::prepareRestore) }
    val openProfile: (AccountProfile) -> Unit = { profile ->
        val account = profile.account
        val url = if (account.platform == Platform.X && account.platformUserId != null) "https://x.com/i/user/${account.platformUserId}" else account.profileUrl
        try { openWebLink(context, url) }
        catch (_: ActivityNotFoundException) { viewModel.reportOpenError() }
    }
    val following: @Composable () -> Unit = {
    FollowingScreen(
        state = state,
        onQuery = viewModel::setQuery, onPlatform = viewModel::setPlatform, onCluesOnly = viewModel::setCluesOnly,
        onRetry = { viewModel.reload() },
        onReceive = receive, onOpenProfile = openProfile,
    )
    }
    Box(Modifier.fillMaxSize()) {
        key(state.dataEpoch) {
            if (state.dataEpoch > 0 && !state.ready) {
                LaunchSurface(state.error != null, { viewModel.reload() }, { settingsStart = "home" })
            } else if (mapKey == null && selection?.isSuccess == true) {
                MapOnboarding(rememberMapLibrary { mapRefresh++ })
            } else if (mapKey == null) {
                LaunchSurface(selection?.isFailure == true, { mapRefresh++ }, { settingsStart = "maps" })
            } else {
                VenueMapScreen(state.allProfiles, null, null, { (context as? Activity)?.finish() }, openProfile, following,
                    onSettings = { settingsStart = "home" }, packageKey = mapKey, onMapSettings = { settingsStart = "maps" }, preloaded = startup?.getOrNull(), active = !settingsOpen)
            }
        }
        AnimatedVisibility(settingsOpen, enter = slideInHorizontally(tween(280)) { it }, exit = slideOutHorizontally(tween(240)) { it }) {
        var aiConfig by remember { mutableStateOf(LlmStore(context).config()) }
        SettingsPanel(state.ready && state.busy == null, state.total,
            { settingsStart = null },
            { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            { exporter.launch("gooz-following-${LocalDate.now()}.json") }, receive, viewModel::forgetLanPair, onMapsChanged = { mapRefresh++ }, initialPage = settingsStart ?: "home", ai = AiSettings(aiConfig, state.llmProgress, { config, saved -> viewModel.saveLlm(config) { aiConfig = config; saved() } }, viewModel::runLlm, viewModel::stopLlm, state.llmReport), onSend = { sendOpen = true },
            onBackup = { backupExporter.launch("gooz-backup-"+LocalDate.now()+".json") },
            onRestore = { restorePicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) })
        }
    }
    state.restoreCounts?.let { (accounts, editions) ->
        AlertDialog(onDismissRequest = viewModel::dismissRestore, title = { Text(strings[R.string.backup_restore]) },
            text = { Text(strings[R.string.backup_replace, accounts, editions]) },
            confirmButton = { TextButton(onClick = viewModel::restore) { Text(strings[R.string.backup_restore]) } },
            dismissButton = { TextButton(onClick = viewModel::dismissRestore) { Text(strings[R.string.text_cancel]) } })
    }
    if (sendOpen) LanSendDialog(state.allProfiles.map { it.account }, { sendOpen = false })
    FollowingDialogs(state, viewModel::confirmImport, viewModel::cancelImport, viewModel::stopLan, viewModel::forgetLanPair)
}

@Composable
fun FollowingScreen(
    state: FollowingState,
    onQuery: (String) -> Unit,
    onPlatform: (Platform?) -> Unit, onCluesOnly: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onOpenProfile: (AccountProfile) -> Unit,
    onReceive: () -> Unit,
) {
    val strings = rememberStrings()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val enabled = state.ready && state.busy == null
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val toggleSearch = {
        searchOpen = !searchOpen
        if (!searchOpen) { focus.clearFocus(); keyboard?.hide() }
    }
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val keyboardCompact = maxHeight < 240.dp && searchOpen
        Column(Modifier.fillMaxSize()) {
            if (!keyboardCompact) DrawerToolbar(strings[R.string.text_following_271, if (state.query.isNotBlank() || state.platform != null || state.cluesOnly) state.filtered.size else state.total]) {
                AppIconButton(toggleSearch) { AppIcon(if (searchOpen) AppIcon.X else AppIcon.Search, if (searchOpen) strings[R.string.text_close_search] else strings[R.string.text_search_following]) }
                AppButton(onReceive, Modifier.testTag("following-import"), enabled = enabled) { Text(strings[if (state.busy == null) R.string.text_import_following else R.string.text_processing], maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (searchOpen) Row(verticalAlignment = Alignment.CenterVertically) {
                    FollowingSearch(state, onQuery, Modifier.weight(1f))
                    if (keyboardCompact) AppIconButton(toggleSearch) { AppIcon(AppIcon.X, strings[R.string.text_close_search]) }
                }
                if (!keyboardCompact) FollowingFilters(state, onPlatform, onCluesOnly)
                if (!state.ready && state.error != null) AppTextButton(onRetry, enabled = state.busy == null) { Text(strings[R.string.text_retry]) }
            }
            FollowingList(state, onOpenProfile, onReceive, Modifier.weight(1f), listState)
        }
    }
}

@Composable
private fun FollowingDialogs(state: FollowingState, onConfirm: () -> Unit, onCancel: () -> Unit,
    onStopReceive: () -> Unit, onForgetDevice: () -> Unit) {
    val strings = rememberStrings()
    if (state.preview == null) state.lan?.let { lan ->
        AlertDialog(
            onDismissRequest = onStopReceive,
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(strings[R.string.text_receive_from_computer]) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings.resolve(lan.message))
                if (lan.address.isNotEmpty()) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(strings[R.string.text_phone_address], style = MaterialTheme.typography.labelMedium)
                    SelectionContainer { Text(lan.address, style = MaterialTheme.typography.titleMedium) }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    Text(if (lan.paired) strings[R.string.text_use_this_code_to_pair_a_different_computer] else strings[R.string.text_first_time_pairing_code], style = MaterialTheme.typography.labelMedium)
                    SelectionContainer { Text(lan.code.chunked(4).joinToString(" "), style = MaterialTheme.typography.headlineMedium) }
                    }
                    }
                    Text(strings[R.string.text_desktop_extension_send_to_phone_keep_this_page_open_receiving_sto], style = MaterialTheme.typography.bodySmall)
                }
            } },
            confirmButton = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTonalButton(onStopReceive, Modifier.fillMaxWidth()) { Text(strings[R.string.text_stop_receiving]) }
                if (lan.paired) AppTextButton(onForgetDevice, Modifier.fillMaxWidth()) { Text(strings[R.string.text_forget_computer]) }
            } },
        )
    }
    state.preview?.let { preview ->
        AlertDialog(
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = onCancel, title = { Text(if (preview.transferId == null) strings[R.string.text_import_list] else strings[R.string.text_list_received_from_computer]) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings[R.string.text_records, if (preview.transferId == null) strings[R.string.text_in_file] else strings[R.string.text_received], preview.received])
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Text(strings[R.string.text_new_updated, preview.result.added, preview.result.updated], Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.titleMedium)
                }
                Text(strings[R.string.text_accounts_after_merging_existing_accounts_are_kept_duplicates_are, preview.result.accounts.size])
                if (preview.received == 0) Text(strings[R.string.text_this_file_contains_no_accounts])
            } },
            confirmButton = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton(onConfirm, Modifier.fillMaxWidth(), enabled = state.busy == null && preview.received > 0) { Text(if (state.busy == null) strings[R.string.text_import_and_save] else strings[R.string.text_saving]) }
                AppTonalButton(onCancel, Modifier.fillMaxWidth(), enabled = state.busy == null) { Text(strings[R.string.text_cancel]) }
            } },
        )
    }

}

@Composable
private fun FollowingSearch(state: FollowingState, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    val strings = rememberStrings()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = state.query, onValueChange = onQuery, modifier = modifier,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); keyboard?.hide() }),
        enabled = state.ready, singleLine = true, shape = MaterialTheme.shapes.medium,
        label = { Text(strings[R.string.text_search_name_bio_id_or_event], maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { AppIcon(AppIcon.Search) },
        trailingIcon = { if (state.query.isNotEmpty()) AppIconButton({ onQuery("") }) { AppIcon(AppIcon.X, strings[R.string.text_clear_search]) } },
    )
}

@Composable
private fun FollowingFilters(state: FollowingState, onPlatform: (Platform?) -> Unit, onCluesOnly: (Boolean) -> Unit) {
    val strings = rememberStrings()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppFilterChip(state.platform == null, { onPlatform(null) }, label = { Text(strings[R.string.text_all]) }, enabled = state.ready)
        Platform.entries.forEach { platform -> AppFilterChip(state.platform == platform, { onPlatform(platform) }, label = { Text(platform.label) }, enabled = state.ready) }
        AppFilterChip(state.cluesOnly, { onCluesOnly(!state.cluesOnly) }, label = { Text(strings[R.string.text_with_clues]) }, enabled = state.ready)
    }
}


