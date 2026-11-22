package app.gooz.android.map.tour

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.data.TourPlan
import app.gooz.android.i18n.rememberStrings
import app.gooz.android.map.VenueMap
import app.gooz.android.map.admission
import app.gooz.android.map.booths.MapClue
import app.gooz.android.map.chooseAdmission
import app.gooz.android.map.routing.tourCandidates
import app.gooz.android.ui.*

/** Preparation occupies one surface; route statistics only appear after there is a route. */
@Composable
internal fun TourSetup(plan: TourPlan, day: Int, venue: VenueMap, clues: List<MapClue>, hasFollowing: Boolean,
    fromCurrent: Boolean, busy: Boolean, includeUndated: Boolean, onUndated: (Boolean) -> Unit,
    onChange: (TourPlan) -> Unit, onGenerate: () -> Unit, onFollowing: () -> Unit, onBrowseBooths: () -> Unit, canStartPosition: Boolean) {
    val strings = rememberStrings()
    val known = tourCandidates(clues, day).size
    val total = tourCandidates(clues, day, true).size
    val pending = total - known
    Surface(Modifier.fillMaxWidth().testTag("tour-setup"), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { AppIcon(AppIcon.Route) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(strings[if (total > 0) R.string.tour_ready_title else R.string.tour_empty_title],
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(if (total > 0) strings[R.string.tour_ready_summary, total]
                        else strings[if (hasFollowing) R.string.tour_no_clues else R.string.tour_no_following],
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (total > 0) {
                Text(strings[R.string.tour_generation_hint], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = .5.dp)
                TourStartPoint(plan, venue, day, fromCurrent, busy, onChange)
                if (pending > 0) {
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).toggleable(includeUndated, enabled = !busy, role = Role.Switch, onValueChange = onUndated)
                        .testTag("tour-include-undated").padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(strings[R.string.tour_include_pending, pending], Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(includeUndated, onCheckedChange = null, enabled = !busy)
                    }
                }
                AppButton(onGenerate, enabled = !busy && (canStartPosition || fromCurrent || plan.admission(venue, day) != null) && (known > 0 || includeUndated && pending > 0),
                    modifier = Modifier.fillMaxWidth().testTag("tour-generate")) {
                    IconLabel(AppIcon.Route, strings[R.string.tour_generate_route])
                }
                if (!busy && known == 0 && !includeUndated && pending > 0) Text(strings[R.string.tour_choose_pending],
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AppTextButton(onBrowseBooths, Modifier.fillMaxWidth().testTag("tour-browse-booths")) {
                    Text(strings[R.string.tour_browse_booths]); Spacer(Modifier.width(8.dp)); AppIcon(AppIcon.ChevronRight)
                }
            } else {
                AppButton(if (hasFollowing) onBrowseBooths else onFollowing,
                    modifier = Modifier.fillMaxWidth().testTag(if (hasFollowing) "tour-browse-booths" else "tour-import-following")) {
                    IconLabel(if (hasFollowing) AppIcon.MapPin else AppIcon.Users,
                        strings[if (hasFollowing) R.string.tour_browse_booths else R.string.text_import_following])
                }
                AppTextButton(if (hasFollowing) onFollowing else onBrowseBooths,
                    Modifier.fillMaxWidth().testTag(if (hasFollowing) "tour-view-following" else "tour-browse-booths")) {
                    Text(strings[if (hasFollowing) R.string.tour_view_following else R.string.tour_browse_booths])
                    Spacer(Modifier.width(8.dp)); AppIcon(AppIcon.ChevronRight)
                }
            }
        }
    }
}

@Composable
internal fun TourStartPoint(plan: TourPlan, venue: VenueMap, day: Int, fromCurrent: Boolean, busy: Boolean, onChange: (TourPlan) -> Unit) {
    val strings = rememberStrings()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (fromCurrent) {
            Row(Modifier.testTag("tour-current-location"), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(AppIcon.LocateFixed)
                Text(strings[R.string.text_start_from_current_location], style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Text(strings[R.string.text_admission_entrance], style = MaterialTheme.typography.labelLarge)
            if (!venue.admissionConfirmed) {
                Text(strings[R.string.map_admission_pending], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("tour-entries"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                venue.admissions.filter { day in it.days }.forEach { admission -> AppFilterChip(plan.admissionId == admission.id,
                    { onChange(plan.chooseAdmission(admission)) }, enabled = !busy,
                    label = { Text(admission.label) }, modifier = Modifier.testTag("tour-admission-${admission.id}")) }
            }
            Text(strings[R.string.admission_choose],
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
