package app.gooz.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.map.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun MapManagementPanel(onChanged: () -> Unit) {
    val strings = rememberStrings()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val store = remember(context) { MapPackageStore(context) }
    val scope = rememberCoroutineScope()
    var maps by remember { mutableStateOf(emptyList<InstalledMap>()) }
    var selected by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var removal by remember { mutableStateOf<InstalledMap?>(null) }
    suspend fun reload() {
        maps = withContext(Dispatchers.IO) { store.maps() }
        selected = store.selected(maps).key
    }
    LaunchedEffect(Unit) { reload() }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) scope.launch {
            busy = true
            val result = withContext(Dispatchers.IO) { runCatching {
                requireNotNull(context.contentResolver.openInputStream(file)).use(store::install)
            } }
            SystemNotice.show(context, strings[if (result.isSuccess) R.string.map_package_imported else R.string.map_package_invalid])
            reload(); busy = false; onChanged()
        }
    }
    Text(strings[R.string.map_library_subtitle], style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        AppTonalButton({ importer.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) }, enabled = !busy,
            modifier = Modifier.testTag("map-package-import")) { IconLabel(AppIcon.Plus, strings[R.string.map_import_package]) }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    maps.forEach { map ->
        val item = map.manifest
        var details by rememberSaveable(map.key) { mutableStateOf(false) }
        SettingsGroup {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(item.dates.joinToString(" · ") { it.substring(5).replace('-', '/') }, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (selected == map.key) AppIcon(AppIcon.Check, strings[R.string.map_in_use], modifier = Modifier.testTag("map-selected-${item.id}"))
                }
                Text(strings[if (map.bundled) R.string.map_included else R.string.map_imported], style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppButton({ scope.launch {
                        busy = true
                        withContext(Dispatchers.IO) { store.select(map) }
                        selected = map.key; busy = false; onChanged()
                    } }, enabled = !busy && selected != map.key, modifier = Modifier.testTag("map-use-${item.id}")) {
                        Text(strings[if (selected == map.key) R.string.map_in_use else R.string.map_use])
                    }
                    AppTextButton({ details = !details }) { Text(strings[R.string.text_map_information]); AppIcon(if (details) AppIcon.ChevronUp else AppIcon.ChevronDown, modifier = Modifier.size(20.dp)) }
                    if (!map.bundled) AppIconButton({ removal = map }, enabled = !busy, modifier = Modifier.testTag("map-remove-${item.id}")) {
                        AppIcon(AppIcon.X, strings[R.string.map_remove])
                    }
                }
                AnimatedVisibility(details) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = .5.dp)
                        Text("${item.author} · ${item.license}\n${item.revision}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(strings[if (item.redistribution == "permission-needed") R.string.map_rights_pending else R.string.map_rights_declared], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AppTextButton({ uri.openUri(item.sourceUrl) }) { Text(strings[R.string.map_official_source]) }
                    }
                }
            }
        }
    }
    removal?.let { map ->
        AlertDialog(onDismissRequest = { removal = null }, title = { Text(strings[R.string.map_remove]) },
            text = { Text(strings[R.string.map_remove_hint]) },
            confirmButton = { AppTextButton({ removal = null; scope.launch {
                busy = true
                withContext(Dispatchers.IO) { store.remove(map) }
                reload(); busy = false; onChanged()
            } }) { Text(strings[R.string.map_remove]) } },
            dismissButton = { AppTextButton({ removal = null }) { Text(strings[R.string.booth_cancel]) } })
    }
}
