package app.gooz.android.map

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.ui.AppFilterChip
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.ui.AppIcon

/** One shared map/date selector for all drawer destinations. */
@Composable
internal fun MapOptions(venue: VenueMap, day: Int, connections: Boolean, onDay: (Int) -> Unit,
    onFocus: (String) -> Unit, onConnections: () -> Unit, onInfo: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val strings = rememberStrings()
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(onClick = { open = !open }, enabled = enabled, modifier = Modifier.testTag("map-options"),
            shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp, color = MaterialTheme.colorScheme.surface) {
            Row(Modifier.height(48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(strings[R.string.text_day_93, venue.title, day], style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                AppIcon(if (open) AppIcon.ChevronUp else AppIcon.ChevronDown, strings[R.string.text_map_and_day], Modifier.size(20.dp))
            }
        }
        DropdownMenu(open, { open = false }, Modifier.width(288.dp).heightIn(max = 480.dp), shape = MaterialTheme.shapes.medium,
            containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    venue.days.forEach { value -> AppFilterChip(day == value, { onDay(value); open = false }, label = { Text(strings[R.string.event_date_day, venue.dates.getOrNull(value - 1)?.substring(5)?.replace("-", "/") ?: "", value]) }, modifier = Modifier.testTag("map-day-$value")) }
                }
                HorizontalDivider()
                Text(strings[R.string.text_map_area], style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf("campus" to strings[R.string.text_venue]) + venue.halls.filterNot { it.closed }.map { it.id to it.name }).forEach { (id, label) ->
                        AppFilterChip(false, { open = false; onFocus(id) }, label = { Text(label) }, modifier = Modifier.testTag("map-focus-$id"))
                    }
                }
                if (venue.connections.isNotEmpty()) AppFilterChip(connections, onConnections, label = { Text(strings[R.string.text_2f_walkways]) }, modifier = Modifier.testTag("map-connections"))
                HorizontalDivider()
                DropdownMenuItem(text = { Text(strings[R.string.text_map_information]) }, leadingIcon = { AppIcon(AppIcon.Info) }, onClick = { open = false; onInfo() })
            }
        }
    }
}
