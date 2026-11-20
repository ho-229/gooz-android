package app.gooz.android.map

import app.gooz.android.data.VisitPriority
import app.gooz.android.data.TourPlan

import app.gooz.android.R
import app.gooz.android.i18n.*
import app.gooz.android.ui.AppIconButton
import app.gooz.android.ui.AppButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.DrawerToolbar
import app.gooz.android.ui.IconLabel

internal val VisitPriority.color: Color get() = when (this) {
    VisitPriority.MUST -> Color(0xFFB63E2B)
    VisitPriority.NORMAL -> Color(0xFF2B6F78)
    VisitPriority.OPTIONAL -> Color(0xFF596273)
}

@Composable
internal fun TourPanel(plan: TourPlan, day: Int, venue: VenueMap, origins: List<GuideNode>, clues: List<MapClue>, busy: Boolean,
    error: String?, distance: Double?, onChange: (TourPlan) -> Unit, onGenerate: (Boolean) -> Unit,
    onSelect: (String) -> Unit, onStart: () -> Unit, onFollowing: () -> Unit, modifier: Modifier,
    inVenue: Boolean = false, canUndo: Boolean = false, canRedo: Boolean = false, onUndo: () -> Unit = {}, onRedo: () -> Unit = {},
    onDragStart: () -> Unit = {}, onDragEnd: () -> Unit = {},
    hasFollowing: Boolean = clues.isNotEmpty(), onBrowseBooths: () -> Unit = {}) {
    val strings = rememberStrings()
    var undated by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val reorder = rememberTourReorder(list, plan.stops.map { it.tableId }, onDragStart, onDragEnd) { id, offset -> onChange(plan.move(id, offset)) }
    Column(modifier) {
            DrawerToolbar(strings[R.string.text_tour_route]) {
                if (plan.stops.isNotEmpty() || canUndo || canRedo) {
                AppIconButton(onUndo, enabled = !busy && canUndo && reorder.dragged == null, modifier = Modifier.testTag("tour-undo")) { AppIcon(AppIcon.RotateCcw, strings[R.string.text_undo]) }
                AppIconButton(onRedo, enabled = !busy && canRedo && reorder.dragged == null, modifier = Modifier.testTag("tour-redo")) {
                    AppIcon(AppIcon.RotateCcw, strings[R.string.text_redo], Modifier.graphicsLayer { scaleX = -1f })
                }
                }
            }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("tour-panel").tourReorderGestures(!busy, reorder), state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (plan.stops.isEmpty()) item {
            TourSetup(plan, day, venue, clues, hasFollowing, inVenue, busy, undated, { undated = it },
                onChange, { onGenerate(undated) }, onFollowing, onBrowseBooths)
        }
        if (plan.stops.isNotEmpty()) item {
            TourStartPoint(plan, venue, day, inVenue, busy, onChange)
        }
        if (plan.stops.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(strings[R.string.text_unvisited_visited, plan.pending.size, plan.stops.size - plan.pending.size], style = MaterialTheme.typography.titleMedium)
                    distance?.let { Text(strings[R.string.text_about, navigationDistance(it)], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (distance == null && plan.pending.isNotEmpty() && error == null && (inVenue || plan.admission(venue, day) != null)) Text(strings[R.string.text_planning_route], style = MaterialTheme.typography.bodySmall)
                }
                AppButton(onStart, enabled = !busy && distance != null && plan.pending.isNotEmpty(), modifier = Modifier.testTag("tour-start")) { IconLabel(AppIcon.Play, strings[R.string.text_start_tour]) }
            }
        }
        if (error != null) item {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        itemsIndexed(plan.stops, key = { _, stop -> stop.tableId }) { index, stop ->
            val names = clues.filter { it.tableId == stop.tableId && (it.day == null || it.day == day) }.map { it.profile.account.title }.distinct().joinToString(" / ")
            TourStopItem(stop, index, plan, names.ifEmpty { venue.byId[stop.tableId]?.routingArea?.let { venue.placesById[it]?.name } ?: strings[R.string.text_added_manually] }, reorder, busy, onChange, onSelect, label = venue.byId[stop.tableId]?.label ?: stop.tableId)
        }
    }
    }
}
