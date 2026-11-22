package app.gooz.android.map.booths

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gooz.android.R
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.ClueContext
import app.gooz.android.analysis.EventClue
import app.gooz.android.data.VisitPriority
import app.gooz.android.i18n.*
import app.gooz.android.map.VenueMap
import app.gooz.android.ui.AccountSummary
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppIconButton
import app.gooz.android.ui.AppTextButton
import app.gooz.android.ui.color
import app.gooz.android.ui.label

/** Artist, source evidence and labels live in the same booth drawer. */
@Composable
internal fun BoothProfile(venue: VenueMap, profile: AccountProfile, clues: List<EventClue>, mapped: List<MapClue>,
    priority: VisitPriority?, onPriority: (VisitPriority) -> Unit, onTable: (String) -> Unit,
    onOpen: () -> Unit, showEvidence: Boolean = false, showPriority: Boolean = true, onEdit: () -> Unit = {}) {
    val strings = rememberStrings()
    val context = androidx.compose.ui.platform.LocalContext.current
    val account = profile.account
    Surface(Modifier.fillMaxWidth().testTag("search-person-${account.key}"),
        shape = MaterialTheme.shapes.medium, color = androidx.compose.ui.graphics.Color.Transparent) {
    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
        AccountSummary(profile, Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("search-open-${account.key}")
            .clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClickLabel = strings[R.string.text_open_profile, account.platform.label], onClick = onOpen)
            .padding(vertical = 6.dp), showBio = false)
        if (showEvidence) SelectionContainer {
            Text(account.bio?.ifBlank { strings[R.string.text_no_bio] } ?: strings[R.string.text_bio_not_imported], style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
        }
        val evidence = remember(clues, profile.clues, showEvidence) {
            (if (clues.isEmpty() && showEvidence) profile.clues else clues)
                .distinctBy { listOf(it.event, it.booth, it.day, it.context, it.field, it.postId, it.excerpt) }
        }
        val visibleClues = remember(evidence, venue) { venue.displayBoothClues(evidence) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                (if (showEvidence) visibleClues else visibleClues.take(1)).forEach { clue ->
                    val absent = clue.reviewed && clue.booth == null && clue.context == ClueContext.NEGATIVE
                    val id = remember(clue, mapped) { mapped.firstOrNull { it.address == clue.booth && it.day == clue.day }?.tableId?.takeIf { !clue.editionExcluded && clue.context == ClueContext.DECLARED } }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).then(if (id != null) Modifier.testTag("search-booth-${account.key}-$id").clickable(role = Role.Button, onClickLabel = strings[R.string.text_view_booth]) { onTable(id) } else Modifier).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (id != null) AppIcon(AppIcon.MapPin, modifier = Modifier.size(18.dp))
                        Column(Modifier.weight(1f)) {
                            Text(clue.booth ?: strings[if (absent) R.string.booth_not_attending else R.string.text_booth_not_stated], style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val note = if (absent) strings[R.string.booth_confirmed] else listOfNotNull(strings.day(clue.day) ?: strings[R.string.text_day_not_stated].takeIf { clue.day == null },
                                strings[R.string.booth_edition_excluded].takeIf { clue.editionExcluded } ?: strings[if (clue.reviewed) R.string.booth_edition_unknown else R.string.booth_edition_pending].takeIf { clue.editionUnspecified },
                                strings[R.string.booth_confirmed].takeIf { clue.reviewed } ?: strings[R.string.booth_manual].takeIf { clue.manual },
                                strings.resolve(clue.context.label).takeIf { clue.context != ClueContext.DECLARED }).distinct().joinToString(" · ")
                            if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (id != null) AppIcon(AppIcon.ChevronRight, modifier = Modifier.size(16.dp))
                    }
                }
            }
            AppIconButton(onEdit, Modifier.testTag("booth-edit-${account.key}")) {
                AppIcon(AppIcon.Pencil, strings[R.string.booth_edit], Modifier.size(18.dp))
            }
            if (showPriority) CompactBoothPriority(priority, onPriority, "search-priority-${account.key}")
        }
        if (showEvidence) evidence.filterNot { it.manual }.forEach { clue ->
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(strings[R.string.text_from, clue.field.label], style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SelectionContainer { Text(clue.excerpt, style = MaterialTheme.typography.bodySmall) }
                clue.postId?.let { id -> AppTextButton({ runCatching { app.gooz.android.ui.openWebLink(context, "https://x.com/i/status/$id") } }) {
                    Text(strings[R.string.open_pinned_post])
                } }
            }
        }
        if (showEvidence && profile.clues.isEmpty()) Text(strings[R.string.text_no_event_clues_found_in_the_name_or_bio], style = MaterialTheme.typography.bodySmall)
        if (!showEvidence) HorizontalDivider(Modifier.padding(top = 10.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
    }
}

@Composable
internal fun BoothPriority(selected: VisitPriority?, onSelect: (VisitPriority) -> Unit, tag: String) {
    val strings = rememberStrings()
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
        .background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        VisitPriority.entries.forEach { priority ->
            val chosen = selected == priority
            Column(Modifier.weight(1f).heightIn(min = 56.dp).clip(MaterialTheme.shapes.small)
                .background(if (chosen) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Transparent)
                .testTag("$tag-${priority.name}").selectable(chosen, role = Role.RadioButton) { onSelect(priority) }
                .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                CompositionLocalProvider(LocalContentColor provides if (chosen) priority.color else MaterialTheme.colorScheme.onSurfaceVariant) {
                    AppIcon(when (priority) { VisitPriority.MUST -> AppIcon.Star; VisitPriority.NORMAL -> AppIcon.Heart; VisitPriority.OPTIONAL -> AppIcon.Clock }, modifier = Modifier.size(20.dp))
                    Text(strings.resolve(priority.label), maxLines = 1, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun CompactBoothPriority(selected: VisitPriority?, onSelect: (VisitPriority) -> Unit, tag: String) {
    val strings = rememberStrings()
    Row {
        VisitPriority.entries.forEach { priority ->
            val chosen = selected == priority
            Column(Modifier.size(48.dp).clip(MaterialTheme.shapes.small)
                .background(if (chosen) priority.color.copy(alpha = .14f) else androidx.compose.ui.graphics.Color.Transparent)
                .testTag("$tag-${priority.name}").selectable(chosen, role = Role.RadioButton) { onSelect(priority) }
                .semantics { contentDescription = strings.resolve(priority.label) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                CompositionLocalProvider(LocalContentColor provides if (chosen) priority.color else MaterialTheme.colorScheme.onSurfaceVariant) {
                    AppIcon(when (priority) { VisitPriority.MUST -> AppIcon.Star; VisitPriority.NORMAL -> AppIcon.Heart; VisitPriority.OPTIONAL -> AppIcon.Clock }, modifier = Modifier.size(16.dp))
                    Text(if (priority == VisitPriority.OPTIONAL) strings[R.string.text_maybe] else strings.resolve(priority.label), fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}
