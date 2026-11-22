package app.gooz.android.map.booths

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.BoothCorrection
import app.gooz.android.data.BoothLocation
import app.gooz.android.data.EditionStatus
import app.gooz.android.i18n.*
import app.gooz.android.map.VenueMap
import app.gooz.android.ui.*

/** Reviewing the form saves its contents without pretending missing information is complete. */
@Composable
internal fun BoothLocationEditor(profile: AccountProfile, venue: VenueMap, day: Int,
    correction: BoothCorrection?, onClose: () -> Unit, onSave: (BoothCorrection?) -> Unit, modifier: Modifier) {
    val strings = rememberStrings()
    val key = "${venue.event}:${profile.account.key}"
    val initial = remember(key) { locationDraft(profile, venue, day, correction) }
    var addresses by rememberSaveable(key) { mutableStateOf(initial.map { it.address }) }
    var chosenIds by rememberSaveable(key) { mutableStateOf(initial.map { it.boothId }) }
    val initialStatus = remember(key) { editionStatus(profile, venue, correction) }
    var statusName by rememberSaveable(key) { mutableStateOf(initialStatus.name) }
    val status = EditionStatus.valueOf(statusName)
    val rows = venue.days.mapIndexed { index, value -> BoothLocation(addresses[index].trim(), value, chosenIds[index]) }
    val suggestedDay = correction?.reviewed != true && rows == initial &&
        profile.clues.any { it.event == venue.event && it.day == null && it.booth != null }
    fun table(row: BoothLocation) = if (row.boothId == null) venue.candidates(row.address, row.day).singleOrNull()
        else venue.byId[row.boothId]?.takeIf { row.day in it.days }
    fun valid(row: BoothLocation) = status == EditionStatus.EXCLUDED || row.address.isBlank() || table(row)?.days?.contains(row.day) == true
    BoxWithConstraints(modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("booth-editor")) {
        val compact = maxHeight < 360.dp
        val besideForm = maxHeight < 160.dp
        // Keep the same TextField nodes when the IME resizes the window. In very short
        // landscape windows, place Confirm beside the form to leave room for an input.
        Layout(modifier = Modifier.fillMaxSize(), content = {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(strings[R.string.booth_edit_title], style = MaterialTheme.typography.titleLarge)
                        Text(profile.account.title, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    AppIconButton(onClose, Modifier.testTag("booth-edit-close")) { AppIcon(AppIcon.X, strings[R.string.booth_cancel]) }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(strings[R.string.booth_edition_label], Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    BoothEditionMenu(status, { statusName = it.name }, "booth-edit-status")
                }
                Text(strings[R.string.booth_edit_status_hint], style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                rows.forEachIndexed { index, row ->
                    OutlinedTextField(addresses[index], { text -> chosenIds = chosenIds.mapIndexed { i, old -> if (i == index) null else old }; addresses = addresses.mapIndexed { i, old -> if (i == index) text else old } },
                        Modifier.fillMaxWidth().testTag("booth-edit-address-${row.day}"), label = { Text(strings[R.string.text_day, row.day]) },
                        placeholder = { Text(strings[R.string.booth_address], maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        enabled = status != EditionStatus.EXCLUDED, shape = MaterialTheme.shapes.medium, singleLine = true,
                        isError = !valid(row) && venue.candidates(row.address, row.day).size <= 1, supportingText = if (!valid(row) && venue.candidates(row.address, row.day).size <= 1) ({
                            Text(strings[if (venue.candidates(row.address).isEmpty()) R.string.booth_invalid else R.string.booth_closed])
                        }) else null)
                    val candidates = venue.candidates(row.address, row.day)
                    if (row.boothId == null && candidates.size > 1 && status != EditionStatus.EXCLUDED) {
                        candidates.forEach { candidate ->
                            AppTextButton({
                                addresses = addresses.mapIndexed { i, old -> if (i == index) candidate.label else old }
                                chosenIds = chosenIds.mapIndexed { i, old -> if (i == index) candidate.id else old }
                            }) { Text("${candidate.label} · ${candidate.level}") }
                        }
                    }
                }
                if (status != EditionStatus.EXCLUDED) {
                    if (suggestedDay) Text(strings[R.string.booth_day_suggestion, day], Modifier.testTag("booth-edit-day-risk"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else if (status == EditionStatus.PENDING) Text(strings[R.string.booth_missing_risk],
                        Modifier.testTag("booth-edit-missing-risk"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (compact) Text(strings[R.string.booth_confirm_hint], Modifier.testTag("booth-edit-confirm-hint"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (besideForm && correction != null) AppTextButton({ onSave(null) }, Modifier.testTag("booth-edit-reset")) { Text(strings[R.string.booth_reset]) }
            }
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!compact) Text(strings[R.string.booth_confirm_hint], Modifier.testTag("booth-edit-confirm-hint"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!besideForm && correction != null) AppTextButton({ onSave(null) }, Modifier.testTag("booth-edit-reset")) { Text(strings[R.string.booth_reset]) }
                    AppButton({ onSave(BoothCorrection(rows.map { it.copy(boothId = table(it)?.id) }, status, reviewed = true)) },
                        Modifier.weight(1f).testTag("booth-edit-save"), enabled = rows.all(::valid)) { Text(strings[R.string.booth_save], maxLines = 1) }
                }
            }
        }) { children, constraints ->
            val gap = if (besideForm) 12.dp.roundToPx() else 0
            val actionWidth = if (besideForm) 112.dp.roundToPx().coerceAtMost(constraints.maxWidth) else constraints.maxWidth
            val actions = children[1].measure(Constraints(minWidth = actionWidth, maxWidth = actionWidth, maxHeight = constraints.maxHeight))
            val form = children[0].measure(Constraints.fixed(
                (constraints.maxWidth - if (besideForm) actions.width + gap else 0).coerceAtLeast(0),
                (constraints.maxHeight - if (besideForm) 0 else actions.height).coerceAtLeast(0)))
            layout(constraints.maxWidth, constraints.maxHeight) {
                form.placeRelative(0, 0)
                actions.placeRelative(if (besideForm) constraints.maxWidth - actions.width else 0,
                    if (besideForm) (constraints.maxHeight - actions.height) / 2 else form.height)
            }
        }
    }
}
