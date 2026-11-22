package app.gooz.android.map.tour

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.gooz.android.R
import app.gooz.android.data.TourPlan
import app.gooz.android.data.TourStop
import app.gooz.android.data.VisitStatus
import app.gooz.android.i18n.*
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppIconButton
import app.gooz.android.ui.color
import app.gooz.android.ui.label

@Composable
internal fun TourStopItem(stop: TourStop, index: Int, plan: TourPlan, subtitle: String, reorder: TourReorder,
    busy: Boolean, onChange: (TourPlan) -> Unit, onSelect: (String) -> Unit,
    navigating: Boolean = false, current: Boolean = false, label: String = stop.tableId) {
    val strings = rememberStrings()
    val dragging = reorder.dragged == stop.tableId
    val visited = stop.status == VisitStatus.VISITED
    Surface(Modifier.fillMaxWidth().testTag("tour-stop-${stop.tableId}")
        .zIndex(if (dragging) 1f else 0f).graphicsLayer { translationY = reorder.translation(stop.tableId) },
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = if (dragging) 6.dp else 0.dp) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (navigating) Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    if (current) AppIcon(AppIcon.ChevronRight, strings[R.string.text_current_destination], Modifier.size(20.dp))
                } else Box(Modifier.size(48.dp).testTag("tour-drag-${stop.tableId}").tourDragHandle(stop.tableId, reorder).semantics {
                    contentDescription = strings[R.string.text_drag_to_reorder, label]
                    stateDescription = strings[R.string.text_item_of, index + 1, plan.stops.size]
                    customActions = if (busy) emptyList() else buildList {
                        if (index > 0) add(CustomAccessibilityAction(strings[R.string.text_move_earlier]) { onChange(plan.move(stop.tableId, -1)); true })
                        if (index < plan.stops.lastIndex) add(CustomAccessibilityAction(strings[R.string.text_move_later]) { onChange(plan.move(stop.tableId, 1)); true })
                    }
                }, contentAlignment = Alignment.Center) {
                    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.outline) { AppIcon(AppIcon.GripVertical, modifier = Modifier.size(20.dp)) }
                }
                Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                    .testTag("tour-inspect-${stop.tableId}").clip(MaterialTheme.shapes.medium).clickable(role = Role.Button) { onSelect(stop.tableId) }.padding(vertical = 4.dp), verticalArrangement = Arrangement.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text((index + 1).toString().padStart(2, '0'), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(label, Modifier.weight(1f, fill = false), overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(strings.resolve(stop.priority.label), Modifier.testTag("tour-priority-label-${stop.tableId}")
                    .clip(MaterialTheme.shapes.small).background(stop.priority.color.copy(alpha = .10f)).padding(horizontal = 6.dp, vertical = 4.dp),
                    color = stop.priority.color, style = MaterialTheme.typography.labelSmall)
                Column(Modifier.size(48.dp).clip(MaterialTheme.shapes.medium).testTag("tour-visited-${stop.tableId}")
                    .semantics { contentDescription = strings[R.string.text_label_174, label, if (visited) strings[R.string.text_visited] else strings[R.string.text_unvisited_176]] }
                    .toggleable(visited, enabled = !busy, role = Role.Checkbox) {
                        onChange(plan.status(stop.tableId, if (it) VisitStatus.VISITED else VisitStatus.PENDING))
                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(22.dp).clip(CircleShape)
                        .background(if (visited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
                        .border(1.dp, if (visited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                        contentAlignment = Alignment.Center) {
                        if (visited) CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimary) { AppIcon(AppIcon.Check, modifier = Modifier.size(14.dp)) }
                    }
                    Text(if (visited) strings[R.string.text_visited] else strings[R.string.text_unvisited_176], fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!navigating) AppIconButton({ onChange(plan.remove(stop.tableId)) }, enabled = !busy) {
                    AppIcon(AppIcon.X, strings[R.string.text_remove, stop.tableId], Modifier.size(18.dp))
                }
            }
        }
    }
}
