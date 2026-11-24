package app.gooz.android.map.booths

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.gooz.android.R
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.EventClue
import app.gooz.android.analysis.ProfileField
import app.gooz.android.data.TourPlan
import app.gooz.android.data.TourStop
import app.gooz.android.data.VisitPriority
import app.gooz.android.data.normalizeText
import app.gooz.android.i18n.*
import app.gooz.android.map.AddressGroup
import app.gooz.android.map.caption
import app.gooz.android.map.addressQuery
import app.gooz.android.map.MapPlace
import app.gooz.android.map.VenueMap
import app.gooz.android.map.VenueTable
import app.gooz.android.ui.AppIcon
import app.gooz.android.ui.AppIconButton
import app.gooz.android.ui.AppTextButton
import app.gooz.android.ui.DrawerToolbar

internal data class CluePerson(val profile: AccountProfile, val clues: List<EventClue>)

internal fun cluePeople(profiles: List<AccountProfile>, venue: VenueMap, day: Int, query: String): List<CluePerson> {
    val event = venue.event
    val needle = normalizeText(query.trim())
    return profiles.mapNotNull { profile ->
        val clues = venue.displayBoothClues(profile.clues.filter { it.event == event }).filter { it.day == null || it.day == day }
        if (clues.isEmpty()) return@mapNotNull null
        if (needle.isEmpty()) return@mapNotNull CluePerson(profile, clues)
        // Omit evidence belonging to another event/day while retaining identity and general bio.
        fun scoped(field: ProfileField, source: String): String {
            val chars = source.toCharArray()
            profile.clues.filter { it.field == field && it !in clues }.forEach { excluded ->
                for (i in excluded.start.coerceAtLeast(0) until excluded.end.coerceAtMost(chars.size)) chars[i] = ' '
            }
            return String(chars)
        }
        val text = normalizeText(listOf(scoped(ProfileField.NAME, profile.account.displayName.orEmpty()),
            scoped(ProfileField.BIO, profile.account.bio.orEmpty()), profile.account.identityLabel, profile.account.platformUserId.orEmpty(), profile.account.handle.orEmpty(),
            clues.joinToString(" ") { "${it.event} ${it.daySearchTerms} ${it.booth.orEmpty()} ${it.excerpt}" }).joinToString(" "))
        if (clues.isEmpty() || (needle.isNotEmpty() && !text.contains(needle))) null else CluePerson(profile, clues)
    }
}

@Composable
internal fun MapSearchPanel(venue: VenueMap, query: String, people: List<CluePerson>,
    tables: List<VenueTable>, places: List<MapPlace>, clues: List<MapClue>, plan: TourPlan,
    priorities: Map<String, VisitPriority>, onPriority: (AccountProfile, VisitPriority) -> Unit,
    onTable: (String) -> Unit, onPlace: (String) -> Unit,
    onOpen: (AccountProfile) -> Unit, modifier: Modifier, onEdit: (AccountProfile) -> Unit = {},
    list: LazyListState = rememberLazyListState(), showBrowseAddresses: Boolean = false, day: Int = 1, onGroup: (AddressGroup) -> Unit = {}, onBrowseAddresses: () -> Unit = {}) {
    val strings = rememberStrings()
    val rows = remember(people, clues, plan.stops, priorities) { boothPersonRows(people, clues, plan.stops, priorities) }
    val matching = remember(venue, query, day) {
        val term = addressQuery(query)
        if (term.isBlank()) emptyList() else venue.addressGroups.filter {
            it.matches(term) && venue.addressTree.members(it).any { table -> day in table.days }
        }
    }
    Column(modifier) {
        if (showBrowseAddresses && venue.tables.isNotEmpty()) {
            AppTextButton(onBrowseAddresses, Modifier.testTag("browse-addresses")) {
                AppIcon(AppIcon.MapPin); Spacer(Modifier.width(8.dp)); Text(strings[R.string.browse_addresses])
            }
        }
        LazyColumn(Modifier.fillMaxSize().testTag("map-search-list"), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(matching.filter { group -> places.none { it.id == group.placeId } }, key = { "group:${it.id}" }) { group ->
                AppTextButton({ onGroup(group) }, Modifier.fillMaxWidth()) {
                    Text(venue.caption(group), Modifier.weight(1f))
                    venue.addressTree.byId[group.parentId]?.let { parent -> Text(venue.caption(parent)) }
                }
            }
            items(places, key = { "place:${it.id}" }, contentType = { "place" }) { place ->
                AppTextButton({ onPlace(place.id) }, Modifier.fillMaxWidth().testTag("map-place-${place.id}")) {
                    Text(place.name, Modifier.weight(1f)); Text(place.level)
                }
            }
            items(tables, key = { "table:${it.id}" }, contentType = { "table" }) { table ->
                AppTextButton({ onTable(table.id) }, Modifier.fillMaxWidth().testTag("map-result-${table.id}")) {
                    AppIcon(AppIcon.MapPin); Spacer(Modifier.width(8.dp)); Text(table.label, Modifier.weight(1f)); Text(strings[R.string.text_view_booth])
                }
            }
            if (people.isEmpty() && tables.isEmpty() && places.isEmpty() && matching.isEmpty()) item {
                Text(if (query.isBlank()) strings[R.string.text_no_artist_clues_for_this_day_yet_import_your_following_list_to_ge] else strings[R.string.text_no_matches_try_another_keyword], style = MaterialTheme.typography.bodyMedium)
            }
            items(rows, key = { "person:${it.person.profile.account.key}" }, contentType = { "person" }) { row ->
                val profile = row.person.profile
                BoothProfile(venue, profile, row.person.clues, row.locations, row.priority,
                    { onPriority(profile, it) }, onTable, { onOpen(profile) }, onEdit = { onEdit(profile) })
            }
        }
    }
}

internal data class BoothPersonRow(val person: CluePerson, val mapped: Set<String>, val priority: VisitPriority?, val locations: List<MapClue>)

/** Build indexes when inputs change, never scan the catalog while composing a scrolling row. */
internal fun boothPersonRows(people: List<CluePerson>, clues: List<MapClue>, stops: List<TourStop>,
    priorities: Map<String, VisitPriority>): List<BoothPersonRow> {
    val locationsByAccount = clues.groupBy { it.profile.account.key }
    val stopOrder = stops.mapIndexed { index, stop -> stop.tableId to (index to stop.priority) }.toMap()
    return people.map { person ->
        val key = person.profile.account.key
        val locations = locationsByAccount[key].orEmpty()
        val mapped = locations.map { it.tableId }.toSet()
        val routePriority = mapped.mapNotNull { stopOrder[it] }.minByOrNull { it.first }?.second
        BoothPersonRow(person, mapped, routePriority ?: mapped.firstNotNullOfOrNull { priorities["booth:$it"] } ?: priorities[key], locations)
    }
}

/** Kept outside scrolling details and lists, so search is always reachable. */
@Composable
internal fun BoothSearchHeader(venue: VenueMap, day: Int, count: Int, query: String, open: Boolean,
    onToggle: () -> Unit, onQuery: (String) -> Unit, compact: Boolean = false) {
    val strings = rememberStrings()
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val example = remember(venue, open, day) {
        if (open) venue.addressGroups.firstNotNullOfOrNull { group ->
            group.aliases.firstOrNull()?.let { alias -> venue.addressTree.booths(group.id, day).firstOrNull()?.let { "$alias ${it.mapLabel}" } }
        } else null
    }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxWidth()) {
        if (!compact || !open) DrawerToolbar(strings[R.string.text_artists_with_clues, count]) {
            AppIconButton(onToggle, Modifier.testTag("booth-search-toggle")) {
                AppIcon(if (open) AppIcon.ChevronUp else AppIcon.Search, if (open) strings[R.string.text_collapse_booth_search] else strings[R.string.text_search_this_event_day])
            }
        }
        if (open) OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).testTag("map-search"),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { focus.clearFocus(); keyboard?.hide() }),
            singleLine = true, placeholder = { Text(example?.let { strings[R.string.search_booth_example, it] } ?: strings[R.string.text_search_day, venue.title, day]) }, shape = MaterialTheme.shapes.medium,
            leadingIcon = {
                if (compact) AppIconButton(onToggle, Modifier.testTag("booth-search-toggle")) { AppIcon(AppIcon.ChevronUp, strings[R.string.text_collapse_booth_search]) }
                else AppIcon(AppIcon.Search)
            },
            trailingIcon = { if (query.isNotEmpty()) AppIconButton({ onQuery("") }) { AppIcon(AppIcon.X, strings[R.string.text_clear_search]) } })
        else if (query.isNotBlank()) AppTextButton(onToggle, Modifier.padding(horizontal = 16.dp), contentPadding = PaddingValues(0.dp)) {
            Text(strings[R.string.text_search, query], maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}
