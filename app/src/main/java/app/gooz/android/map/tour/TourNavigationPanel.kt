package app.gooz.android.map.tour

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.data.TourPlan
import app.gooz.android.i18n.*
import app.gooz.android.map.VenueMap
import app.gooz.android.map.booths.MapClue
import app.gooz.android.map.routing.TrackedRoute
import kotlin.math.ceil

/** Navigation and its itinerary share one drawer, so stops never disappear behind another screen. */
@Composable
internal fun TourNavigationPanel(path: TrackedRoute, state: NavigationState, arrived: Boolean,
    plan: TourPlan, remaining: Int, clues: List<MapClue>, venue: VenueMap,
    onEnd: () -> Unit,
    onChange: (TourPlan) -> Unit, onInspect: (String) -> Unit, modifier: Modifier = Modifier, collapsed: Boolean = false) {
    val strings = rememberStrings()
    val list = rememberLazyListState()
    val reorder = rememberTourReorder(list, plan.stops.map { it.tableId }) { _, _ -> }
    LaunchedEffect(collapsed, path.route.destination.id) {
        if (collapsed) {
            val current = plan.stops.indexOfFirst { it.tableId == path.route.destination.id }
            if (current >= 0) list.scrollToItem(current)
        }
    }
    Column(modifier) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).testTag("tour-navigation-summary"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (arrived) strings[R.string.text_route_completed] else strings[R.string.text_to, path.route.destination.name], Modifier.weight(1f).testTag("navigation-destination"),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    app.gooz.android.ui.AppTonalButton(onEnd, Modifier.testTag("navigation-end")) { Text(if (arrived) strings[R.string.text_done] else strings[R.string.text_end]) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (arrived) strings[R.string.text_unvisited_booths_remain_in_your_list] else strings[R.string.text_remaining, navigationDistance(path.remaining(state.progress))], Modifier.testTag("navigation-remaining"), style = MaterialTheme.typography.titleMedium)
                        Text(if (arrived) strings[R.string.text_unvisited, plan.pending.size] else strings[R.string.text_next_stop_in_about_min, ceil(path.remaining(state.progress) / 1.35 / 60).toInt().coerceAtLeast(1)], style = MaterialTheme.typography.bodySmall)
                        Text(if (arrived) strings[R.string.text_route_completed_unvisited, plan.pending.size] else strings[R.string.text_stops_remaining, remaining],
                            Modifier.testTag("tour-progress"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant, thickness = .5.dp)
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("tour-navigation-list"), state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(plan.stops, key = { _, stop -> stop.tableId }) { index, stop ->
            val names = clues.filter { it.tableId == stop.tableId }.map { it.profile.account.title }.distinct().joinToString(" / ")
            TourStopItem(stop, index, plan, names.ifEmpty { venue.byId[stop.tableId]?.routingArea?.let { venue.placesById[it]?.name }.orEmpty() },
                reorder, false, onChange, onInspect, navigating = true, current = !arrived && path.route.destination.id == stop.tableId, label = venue.byId[stop.tableId]?.label ?: stop.tableId)
        }
        }
    }
}
