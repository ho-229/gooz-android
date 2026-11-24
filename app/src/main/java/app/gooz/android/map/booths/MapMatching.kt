package app.gooz.android.map.booths

import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.ClueContext
import app.gooz.android.map.VenueTable
import app.gooz.android.map.VenueMap
import app.gooz.android.map.findGroupAddress

data class MapClue(val profile: AccountProfile, val tableId: String, val day: Int?, val address: String, val excerpt: String,
    val needsConfirmation: Boolean = false)

object MapMatching {
    fun clues(profiles: List<AccountProfile>, venue: VenueMap): List<MapClue> = profiles.flatMap { profile ->
        venue.displayBoothClues(profile.clues).filter { it.event == venue.event && !it.editionExcluded && it.context == ClueContext.DECLARED && it.booth != null }.mapNotNull { clue ->
            val day = clue.day
            if (day != null && day !in venue.days) return@mapNotNull null
            val address = clue.booth ?: return@mapNotNull null
            val id = if (clue.boothId != null) venue.byId[clue.boothId]?.takeIf { day == null || day in it.days }?.id
                else venue.resolve(address, day)
            if (id == null) return@mapNotNull null
            MapClue(profile, id, day, address, clue.excerpt,
                needsConfirmation = !clue.reviewed && (day == null || (clue.editionUnspecified && !clue.confirmed)))
        }.distinctBy { Triple(it.tableId, it.day, it.address) }
    }
}

internal fun matchingBooths(venue: VenueMap, query: String, day: Int, clues: List<MapClue>, people: List<CluePerson>): List<VenueTable> {
    val term = query.trim()
    if (term.isEmpty()) return emptyList()
    val exactIds = venue.candidates(term, day).map { it.id }.toSet()
    val numbered = venue.findGroupAddress(term, day)
    val accounts = people.map { it.profile.account.key }.toSet()
    val artistBooths = clues.filter { it.profile.account.key in accounts }.map { it.tableId }.toSet()
    val matches = venue.tables.asSequence().filter { table ->
        day in table.days && (table.id in exactIds || table.id in artistBooths ||
            (exactIds.isEmpty() && (term in table.label || table.aliases.any { term in it })))
    }
    return (numbered.asSequence() + matches).distinctBy { it.id }.take(20).toList()
}
