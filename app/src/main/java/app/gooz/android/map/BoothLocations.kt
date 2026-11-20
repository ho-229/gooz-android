package app.gooz.android.map

import app.gooz.android.data.readStoredBoothLocations
import app.gooz.android.data.encodeBoothLocations
import app.gooz.android.data.BoothCorrection
import app.gooz.android.data.BoothLocation

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import app.gooz.android.analysis.*
import app.gooz.android.data.EditionStatus
import org.json.JSONObject
import org.json.JSONArray
import java.time.LocalDate
import java.text.Normalizer

private val calendarDate = Regex("(?<![0-9])([0-9]{1,2})[/月]([0-9]{1,2})(?:日)?(?![0-9])")

internal fun venueProfiles(profiles: List<AccountProfile>, venue: VenueMap,
    corrections: Map<String, BoothCorrection> = emptyMap()): List<AccountProfile> = profiles.map { profile ->
    val rawClues = profile.clues
    val explicit = rawClues.filter { !it.editionUnspecified && (it.seriesId == venue.seriesId || it.event == venue.event) }.map { it.event }.toSet()
    val clues = rawClues.mapNotNull { clue ->
        if (clue.seriesId != venue.seriesId && clue.event != venue.event) return@mapNotNull clue
        if (!clue.editionUnspecified && clue.event != venue.event) return@mapNotNull clue
        if (explicit.isNotEmpty() && venue.event !in explicit) return@mapNotNull clue
        val weekdayDay = clue.weekday?.let { weekday -> venue.dates.indexOfFirst {
            runCatching { LocalDate.parse(it).dayOfWeek.value == weekday }.getOrDefault(false)
        }.takeIf { it >= 0 }?.plus(1) }
        val excerpt = Normalizer.normalize(clue.excerpt, Normalizer.Form.NFKC)
        val statedDates = calendarDate.findAll(excerpt)
            .map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.toSet()
        val dateDays = venue.dates.mapIndexedNotNull { index, value ->
            val date = LocalDate.parse(value)
            (index + 1).takeIf { (date.monthValue to date.dayOfMonth) in statedDates }
        }
        val namedDays = venue.vocabulary.dayTerms.filter { (_, pattern) -> pattern.containsMatchIn(excerpt) }.map { it.first }
        val calendarDays = (namedDays + listOfNotNull(weekdayDay) + dateDays + listOfNotNull(clue.day)).distinct()
        if (calendarDays.size > 1) return@mapNotNull clue.copy(context = ClueContext.UNCERTAIN)
        // A Wednesday-only clue cannot be assigned to this Saturday/Sunday edition.
        if (clue.weekday != null && weekdayDay == null) return@mapNotNull clue
        val day = calendarDays.singleOrNull()
        clue.copy(event = venue.event, day = clue.day ?: day)
    }
    val correction = corrections[profile.account.key]
    fun matches(clue: EventClue, row: BoothLocation) = clue.event == venue.event &&
        (clue.day == row.day || (clue.day == null && row.address.isNotBlank() && venue.sameAddress(clue.booth, row.address, row.day)))
    val rows = correction?.locations.orEmpty()
    val located = clues.filter { clue -> if (correction?.reviewed == true) clue.event != venue.event else rows.none { matches(clue, it) } } + rows.flatMap { row ->
        if (correction?.reviewed == true) {
            // Blank dates in a confirmed form explicitly mean not attending that day.
            if (row.address.isBlank()) return@flatMap emptyList()
            val sources = clues.filter { it.event == venue.event && row.address.isNotBlank() &&
                venue.sameAddress(it.booth, row.address, row.day) && (it.day == null || it.day == row.day) }
            val originals = sources.ifEmpty { listOf(EventClue(venue.event, ProfileField.NAME, ClueContext.DECLARED, "", 0, 0, null, null, manual = true)) }
            return@flatMap originals.map { source -> source.copy(day = row.day, booth = row.address.ifBlank { null }, boothId = row.boothId,
                reviewed = true, context = ClueContext.DECLARED, weekday = null,
                editionUnspecified = editionStatus(profile, venue, correction) == EditionStatus.PENDING) }
        }
        if (row.address.isBlank()) return@flatMap emptyList()
        val sources = clues.filter { matches(it, row) && (row.address.isBlank() || venue.sameAddress(it.booth, row.address, row.day)) }
        val originals = sources.ifEmpty { listOf(EventClue(venue.event, ProfileField.NAME, ClueContext.DECLARED, "", 0, 0,
            row.day, row.address, manual = true,
            editionUnspecified = editionStatus(profile, venue, correction) == EditionStatus.PENDING)) }
        originals.map { clue -> clue.copy(day = row.day, booth = row.address, boothId = row.boothId) }
    }
    // Keep an all-empty review editable in the catalog; it must never create a route stop.
    val reviewedAbsence = if (correction?.reviewed == true && rows.all { it.address.isBlank() }) {
        listOf(EventClue(venue.event, ProfileField.NAME, ClueContext.NEGATIVE, "", 0, 0, null, null,
            manual = true, reviewed = true, editionUnspecified = correction.status == EditionStatus.PENDING))
    } else emptyList()
    profile.copy(clues = (located + reviewedAbsence).map { clue ->
        val status = correction?.status
        if (clue.event != venue.event || status == null) clue else clue.copy(
            context = if (status == EditionStatus.CONFIRMED && !(clue.reviewed && clue.booth == null)) ClueContext.DECLARED else clue.context,
            editionUnspecified = status == EditionStatus.PENDING, confirmed = status == EditionStatus.CONFIRMED,
            editionExcluded = status == EditionStatus.EXCLUDED)
    })
}

internal fun editionStatus(profile: AccountProfile, venue: VenueMap, correction: BoothCorrection?): EditionStatus =
    correction?.status ?: if (profile.clues.any { it.event == venue.event && !it.editionUnspecified && it.context == ClueContext.DECLARED })
        EditionStatus.CONFIRMED else EditionStatus.PENDING

internal fun locationDraft(profile: AccountProfile, venue: VenueMap, fallbackDay: Int, correction: BoothCorrection?): List<BoothLocation> {
    val inferred = venue.displayBoothClues(profile.clues.filter { it.event == venue.event && !it.booth.isNullOrBlank() })
    return venue.days.map { day -> correction?.locations?.find { it.day == day } ?: (inferred.firstOrNull { it.day == day }
        ?: inferred.firstOrNull { it.day == null && day == fallbackDay })?.let {
        BoothLocation(it.booth.orEmpty(), day)
    } ?: BoothLocation("", day) }
}

@Composable
internal fun rememberBoothLocations(event: String): MutableState<Map<String, BoothCorrection>> {
    val context = LocalContext.current
    val prefs = LocalTourPreferences.current ?: remember(context) { context.getSharedPreferences("tour-plans-v1", 0) }
    val key = "$event-booth-locations-by-day"
    val state = remember(prefs, key) { mutableStateOf(runCatching {
        readStoredBoothLocations(JSONObject(prefs.getString(key, "{}").orEmpty()))
    }.getOrDefault(emptyMap())) }
    LaunchedEffect(prefs, key, state.value) {
        prefs.edit().putString(key, encodeBoothLocations(state.value)).remove("$event-confirmed-locations").apply()
    }
    return state
}

/** Collapse compatible locations while retaining the separate source evidence. */
internal fun VenueMap.displayBoothClues(clues: List<EventClue>): List<EventClue> {
    val placements = clues.filter { it.booth != null && it.context == ClueContext.DECLARED }
    // A generic event mention is supporting evidence, not another unknown-day appearance.
    val visible = clues.filterNot { clue -> clue.booth == null && !clue.reviewed &&
        clue.context in setOf(ClueContext.MENTION, ClueContext.DECLARED) && placements.any {
            it.event == clue.event && it.editionExcluded == clue.editionExcluded && (clue.day == null || clue.day == it.day)
        }
    }
    val syntax = rules.boothSyntax
    val parts = visible.mapNotNull { it.booth }.distinct().associateWith { syntax?.whole(it) }
    return visible.groupBy {
        val label = parts[it.booth]?.label ?: it.booth
        listOf(it.event, it.day, it.boothId ?: label?.let { text -> resolve(text, it.day) ?: text },
            it.context, it.editionExcluded)
    }.values.flatMap { group ->
        fun suffix(c: EventClue) = parts[c.booth]?.detail.orEmpty()
        val detailed = group.filter { suffix(it).isNotEmpty() }
        val combined = detailed.filter { suffix(it) in syntax?.combinedDetails.orEmpty() }
        val candidates = combined.ifEmpty { detailed.ifEmpty { group } }
        candidates.groupBy(::suffix).values.map { same ->
            same.sortedWith(compareBy<EventClue> { it.editionUnspecified }.thenBy { !it.manual }).first()
                .copy(editionUnspecified = group.all { it.editionUnspecified }, confirmed = group.any { it.confirmed }, reviewed = group.any { it.reviewed })
        }
    }.sortedWith(compareBy({ it.event }, { it.booth == null }, { it.day ?: Int.MAX_VALUE }, { it.booth.orEmpty() }))
}

