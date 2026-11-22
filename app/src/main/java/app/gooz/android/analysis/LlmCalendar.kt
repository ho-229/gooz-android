package app.gooz.android.analysis

import app.gooz.android.data.Account
import app.gooz.android.map.*
import app.gooz.android.map.rules.EditionVocabulary
import app.gooz.android.map.rules.literalWords
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONObject

/** Trusted calendar metadata; the model supplies the semantic judgment and a verifiable citation. */
internal data class LlmCalendar(val event: String, val previousEnd: LocalDate?, val start: LocalDate, val end: LocalDate, val timeZone: String, val vocabulary: EditionVocabulary) {
    fun json() = JSONObject().put("event", event).put("previousEditionEnd", previousEnd?.toString() ?: JSONObject.NULL)
        .put("start", start.toString()).put("end", end.toString()).put("timezone", timeZone)

    private val offSeason = literalWords(vocabulary.rules.offSeasonTerms)

    fun supports(account: Account, source: String, quote: String): Boolean {
        val post = account.pinnedPosts.orEmpty().find { "pinned:${it.id}" == source } ?: return false
        val posted = post.createdAt?.atZone(ZoneId.of(timeZone))?.toLocalDate() ?: return false
        if (previousEnd == null || posted <= previousEnd || posted >= start || !post.text.contains(quote)) return false
        val text = Normalizer.normalize(quote, Normalizer.Form.NFKC)
        if (vocabulary.rules.recognition.seriesTerms?.containsMatchIn(text) != true) return false
        // The time window cannot turn a retrospective, cancellation, or next-year plan into this event.
        if (Regex("去年|昨年|来年|再来年|次の次|不参加|欠席|落選|辞退|キャンセル|参加しません|参加でき|参加しました|お疲れ|ありがとうございました|(?i:last year|next year|cancelled|not attending)").containsMatchIn(text)) return false
        val explicit = vocabulary.mentions(text).map { it.event }.toSet()
        if (explicit.isNotEmpty() && explicit != setOf(event)) return false
        if (offSeason?.containsMatchIn(text) == true) return false
        return true
    }

    companion object {
        fun forVenue(venue: VenueMap, editions: Map<String, List<String>>): LlmCalendar {
            val start = LocalDate.parse(venue.dates.first())
            val previous = venue.rules.previousEditionId?.let(editions::get)?.map(LocalDate::parse)?.maxOrNull()?.takeIf { it < start }
            return LlmCalendar(venue.event, previous, start, LocalDate.parse(venue.dates.last()), venue.timeZone, venue.vocabulary)
        }
    }
}
