package app.gooz.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.icu.text.DateIntervalFormat
import android.icu.util.TimeZone
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.map.*
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MapLibrary(
    val maps: List<InstalledMap>?,
    val selected: String?,
    val busy: Boolean,
    val importFile: () -> Unit,
    val select: (InstalledMap) -> Unit,
    val remove: (InstalledMap) -> Unit,
)

@Composable
internal fun rememberMapLibrary(onChanged: () -> Unit): MapLibrary {
    val context = LocalContext.current
    val strings = rememberStrings()
    val store = remember(context) { MapPackageStore(context) }
    val scope = rememberCoroutineScope()
    var maps by remember { mutableStateOf<List<InstalledMap>?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    suspend fun reload() {
        val (available, current) = withContext(Dispatchers.IO) {
            val available = store.maps()
            available to store.selected(available)?.key
        }
        maps = available
        selected = current
    }
    LaunchedEffect(store) { reload() }
    fun update(importing: Boolean = false, operation: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { operation() }
                reload()
                if (importing) SystemNotice.show(context, strings[R.string.map_package_imported])
                onChanged()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                SystemNotice.show(context, strings[if (importing) R.string.map_package_invalid else R.string.map_update_failed])
            } finally {
                busy = false
            }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        if (file != null) update(importing = true) {
            requireNotNull(context.contentResolver.openInputStream(file)).use(store::install)
        }
    }
    return MapLibrary(maps, selected, busy,
        { importer.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
        { map -> update { store.select(map) } }, { map -> update { store.remove(map) } })
}

@Composable
internal fun mapDates(days: List<String>): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(days, locale) {
        val formatter = DateIntervalFormat.getInstance("yMMMd", locale).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val dates = days.map(LocalDate::parse)
        buildList {
            var start = dates.first()
            dates.forEachIndexed { index, day ->
                if (dates.getOrNull(index + 1) != day.plusDays(1)) {
                    add(formatter.format(android.icu.util.DateInterval(
                        start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                        day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                    )))
                    dates.getOrNull(index + 1)?.let { start = it }
                }
            }
        }.joinToString(" · ")
    }
}

@Composable
internal fun MapManagementPanel(library: MapLibrary) {
    val strings = rememberStrings()
    val maps = library.maps
    if (maps == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    var infoKey by rememberSaveable { mutableStateOf<String?>(null) }
    var removalKey by rememberSaveable { mutableStateOf<String?>(null) }
    if (maps.isEmpty()) {
        Text(strings[R.string.map_setup_hint], style = MaterialTheme.typography.bodyMedium)
        return
    }
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        maps.forEach { map ->
            MapLibraryRow(map, map.key == library.selected, !library.busy,
                onSelect = { library.select(map) },
                onInfo = { infoKey = map.key },
                onRemove = { removalKey = map.key })
        }
    }
    maps.find { it.key == infoKey }?.let { map -> MapPackageInfoDialog(map) { infoKey = null } }
    maps.find { it.key == removalKey }?.let { map ->
        AlertDialog(onDismissRequest = { removalKey = null }, title = { Text(map.manifest.title) },
            text = { Text(strings[R.string.map_remove_hint]) },
            confirmButton = { AppTextButton({
                removalKey = null
                library.remove(map)
            }, enabled = !library.busy) { Text(strings[R.string.map_remove]) } },
            dismissButton = { AppTextButton({ removalKey = null }) { Text(strings[R.string.booth_cancel]) } })
    }
}

@Composable
private fun MapLibraryRow(map: InstalledMap, current: Boolean, enabled: Boolean,
    onSelect: () -> Unit, onInfo: () -> Unit, onRemove: () -> Unit) {
    val strings = rememberStrings()
    val uri = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val item = map.manifest
    Surface(shape = MaterialTheme.shapes.large, color = colors.surface) {
        Row(Modifier.fillMaxWidth()
            .selectable(current, enabled = enabled, role = Role.RadioButton) { if (!current) onSelect() }
            .testTag(if (current) "map-selected-${item.id}" else "map-use-${item.id}")
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Surface(Modifier.size(36.dp), shape = MaterialTheme.shapes.medium,
                color = if (current) colors.primary else colors.surfaceContainer,
                contentColor = if (current) colors.onPrimary else colors.onSurfaceVariant) {
                Box(contentAlignment = Alignment.Center) {
                    AppIcon(if (current) AppIcon.Check else AppIcon.Map, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(mapDates(item.dates), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                AppIconButton(onInfo, Modifier.testTag("map-notes-${item.id}")) {
                    AppIcon(AppIcon.Info, strings[R.string.map_versions_licenses, item.title], Modifier.size(20.dp))
                }
                if (!map.bundled) AppIconButton(onRemove, Modifier.testTag("map-remove-${item.id}"), enabled) {
                    AppIcon(AppIcon.Trash, strings[R.string.map_remove_named, item.title], Modifier.size(20.dp))
                }
                AppIconButton({ uri.openUri(item.sourceUrl) }, Modifier.testTag("map-source-${item.id}")) {
                    AppIcon(AppIcon.ExternalLink, strings[R.string.map_source_named, item.title], Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun MapPackageInfoDialog(map: InstalledMap, onDismiss: () -> Unit) {
    val strings = rememberStrings()
    val item = map.manifest
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.large,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(item.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings[if (map.bundled) R.string.map_included else R.string.map_imported] + " · " + item.revision)
                Text("${item.author} · ${item.license}")
                Text(strings[if (item.redistribution == "permission-needed") R.string.map_rights_pending else R.string.map_rights_declared],
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { AppTextButton(onDismiss) { Text(strings[R.string.text_got_it]) } },
    )
}
