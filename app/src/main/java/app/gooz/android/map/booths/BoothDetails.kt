package app.gooz.android.map.booths

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.VisitPriority
import app.gooz.android.i18n.*
import app.gooz.android.map.VenueMap
import app.gooz.android.map.VenueTable
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppTextButton
import app.gooz.android.ui.IconLabel

@Composable
internal fun BoothDetails(venue: VenueMap, table: VenueTable, clues: List<MapClue>, priority: VisitPriority?,
    onPriority: (VisitPriority) -> Unit, onOpen: (AccountProfile) -> Unit,
    onTable: (String) -> Unit, onNavigate: (() -> Unit)?, onEdit: (AccountProfile) -> Unit = {}) {
    val strings = rememberStrings()
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (table.level.isNotBlank()) Text(table.level, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        BoothPriority(priority, onPriority, "booth-priority-${table.id}")
        if (onNavigate != null) AppTextButton(onNavigate, Modifier.testTag("map-navigate")) { IconLabel(AppIcon.Route, strings[R.string.text_directions]) }
        if (clues.isEmpty()) Text(strings[R.string.text_no_followed_accounts_are_linked_to_this_booth], style = MaterialTheme.typography.bodySmall)
        clues.groupBy { it.profile.account.key }.values.forEachIndexed { index, group ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            val profile = group.first().profile
            BoothProfile(venue, profile, profile.clues.filter { clue -> group.any { it.address == clue.booth && it.day == clue.day } },
                group, priority, onPriority, onTable, { onOpen(profile) }, showEvidence = true, showPriority = false, onEdit = { onEdit(profile) })
        }
    }
}
