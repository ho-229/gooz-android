package app.gooz.android.map

import app.gooz.android.data.encodeBoothLocations
import app.gooz.android.data.BoothCorrection
import app.gooz.android.data.BoothLocation
import app.gooz.android.data.VisitPriority
import app.gooz.android.data.TourPlan

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.EditionStatus
import app.gooz.android.data.dataJson
import java.time.Instant

internal data class BrowserEditResult(val locations: Map<String, BoothCorrection>, val priorities: Map<String, VisitPriority>,
    val tour: TourPlan, val applied: Map<String, String>)

/** Each browser field revision is applied once. Subsequent local edits survive repeat imports. */
internal fun applyBrowserEdits(profiles: List<AccountProfile>, venue: VenueMap, day: Int,
    locations: Map<String, BoothCorrection>, priorities: Map<String, VisitPriority>, tour: TourPlan,
    applied: Map<String, String>): BrowserEditResult {
    var nextLocations = locations; var nextPriorities = priorities; var nextTour = tour
    val revisions = applied.toMutableMap()
    profiles.forEach { profile ->
        val edit = profile.account.eventEdits[venue.event] ?: return@forEach
        val account = profile.account.key
        edit.edition?.let { field ->
            val key = "$account:edition"
            if (revisions[key] != field.updatedAt.toString()) {
                nextLocations = nextLocations + (account to (nextLocations[account] ?: BoothCorrection()).copy(status = field.value))
                revisions[key] = field.updatedAt.toString()
            }
        }
        edit.locations?.let { field ->
            val key = "$account:locations"
            if (revisions[key] != field.updatedAt.toString() && field.value.orEmpty().all { location ->
                location.day in venue.days && (nextLocations[account]?.status == EditionStatus.EXCLUDED ||
                    location.address.isBlank() || venue.resolve(location.address, location.day) != null)
            }) {
                val previous = revisions[key]?.let { Instant.parse(it) }
                val changes = field.value.orEmpty().filter { previous == null || (it.updatedAt ?: field.updatedAt) > previous }
                val current = nextLocations[account] ?: BoothCorrection()
                nextLocations = nextLocations + (account to current.copy(locations = if (field.value == null) emptyList() else
                    (current.locations.filterNot { old -> changes.any { it.day == old.day } } +
                        changes.map { BoothLocation(it.address, it.day) }).sortedBy { it.day }))
                revisions[key] = field.updatedAt.toString()
            }
        }
        edit.priorities[day]?.let { field ->
            val key = "$account:priority:$day"
            if (revisions[key] != field.updatedAt.toString()) {
                val matched = MapMatching.clues(venueProfiles(listOf(profile), venue, nextLocations), venue)
                    .filter { (it.day == null || it.day == day) && day in venue.byId.getValue(it.tableId).days }.map { it.tableId }.toSet()
                val value = field.value?.let(VisitPriority::valueOf)
                val keys = matched.map { "booth:$it" }.toSet() + account
                nextPriorities = if (value == null) nextPriorities - keys else nextPriorities + keys.associateWith { value }
                nextTour = nextTour.copy(stops = nextTour.stops.map { if (it.tableId in matched) it.copy(priority = value ?: VisitPriority.NORMAL) else it })
                revisions[key] = field.updatedAt.toString()
            }
        }
    }
    return BrowserEditResult(nextLocations, nextPriorities, nextTour, revisions)
}

@Composable
internal fun BrowserEventEdits(profiles: List<AccountProfile>, venue: VenueMap, day: Int,
    locations: Map<String, BoothCorrection>, priorities: Map<String, VisitPriority>, tour: TourPlan,
    onApply: (BrowserEditResult) -> Unit) {
    val context = LocalContext.current
    val prefs = LocalTourPreferences.current ?: remember(context) { context.getSharedPreferences("tour-plans-v1", 0) }
    val imports = remember(profiles, venue.event) { profiles.filter { venue.event in it.account.eventEdits } }
    LaunchedEffect(imports, venue.event, day) {
        if (imports.isEmpty()) return@LaunchedEffect
        val key = "${venue.event}-browser-edits"
        val applied = dataJson.decodeFromString<Map<String, String>>(prefs.getString(key, "{}").orEmpty())
        val result = applyBrowserEdits(imports, venue, day, locations, priorities, tour, applied)
        if (applied == result.applied) return@LaunchedEffect
        // Store the imported annotations and receipts together before updating the composition.
        val loc = encodeBoothLocations(result.locations)
        val labels = dataJson.encodeToString(result.priorities)
        val receipts = dataJson.encodeToString(result.applied)
        prefs.edit().putString(key, receipts).putString("${venue.event}-booth-locations-by-day", loc)
            .putString("${venue.event}-$day-clue-priorities", labels)
            .putString("${venue.event}-$day", result.tour.encode()).apply()
        onApply(result)
    }
}
