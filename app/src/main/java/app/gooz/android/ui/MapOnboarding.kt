package app.gooz.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.i18n.rememberStrings

@Composable
internal fun MapOnboarding(library: MapLibrary) {
    val maps = library.maps
    val busy = library.busy
    val strings = rememberStrings()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFFF1F1EC)).safeDrawingPadding().testTag("map-onboarding")) {
        val wide = maxWidth > maxHeight && maxWidth >= 600.dp
        val sheetHeight = if (wide) maxHeight else maxHeight * .74f
        val artwork: @Composable (Modifier) -> Unit = { modifier ->
            Image(painterResource(R.drawable.map_setup_route), null, modifier)
        }
        val picker: @Composable (Modifier) -> Unit = { modifier ->
            Surface(modifier, color = MaterialTheme.colorScheme.background,
                shape = if (wide) RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
                    else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
                Column(Modifier.widthIn(max = 560.dp).heightIn(max = sheetHeight)
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(strings[if (maps?.isEmpty() == true) R.string.map_setup_empty_title else R.string.map_setup_title],
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        if (maps?.isEmpty() == true) {
                            Text(strings[R.string.map_setup_hint], style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else if (!maps.isNullOrEmpty()) {
                            SettingsGroup {
                                maps.forEachIndexed { index, map ->
                                    if (index > 0) HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp),
                                        thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                                    SettingsAction(map.manifest.title, mapDates(map.manifest.dates), AppIcon.Map, !busy,
                                        { library.select(map) }, "map-use-${map.manifest.id}")
                                }
                            }
                        }
                    }
                    val action = Modifier.fillMaxWidth().testTag("map-package-import")
                    if (busy || maps == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (maps.isNullOrEmpty()) {
                        AppButton(library.importFile, action, enabled = maps != null && !busy) {
                            IconLabel(AppIcon.Download, strings[R.string.map_import_package])
                        }
                    } else {
                        AppTonalButton(library.importFile, action, enabled = !busy) {
                            IconLabel(AppIcon.Plus, strings[R.string.map_import_package])
                        }
                    }
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                artwork(Modifier.weight(1f).fillMaxHeight())
                picker(Modifier.weight(1.2f))
            }
        } else {
            Column(Modifier.align(Alignment.Center).widthIn(max = 600.dp).fillMaxSize()) {
                artwork(Modifier.fillMaxWidth().weight(1f))
                picker(Modifier.fillMaxWidth())
            }
        }
    }
}
