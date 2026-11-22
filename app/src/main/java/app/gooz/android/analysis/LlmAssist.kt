package app.gooz.android.analysis

import app.gooz.android.data.Account
import app.gooz.android.map.*
import app.gooz.android.map.booths.*
import app.gooz.android.map.rules.BoothSyntax
import app.gooz.android.network.*
import java.net.URI
import java.security.MessageDigest
import java.text.Normalizer
import java.time.LocalDate
import org.json.JSONObject

internal data class LlmConfig(val baseUrl: String = "", val apiKey: String = "", val model: String = "") {
    val configured: Boolean get() = runCatching { endpoint() }.isSuccess
    fun endpoint(): String {
        val uri = URI(baseUrl.trim().trimEnd('/'))
        require(uri.host != null && uri.userInfo == null && uri.rawQuery == null && uri.fragment == null)
        require(uri.scheme == "https" || (uri.scheme == "http" && (privateIpv4(uri.host) || uri.host == "localhost")))
        require(model.isNotBlank() && apiKey.isNotBlank() && !apiKey.contains('\n') && !apiKey.contains('\r'))
        return uri.toString().let { if (it.endsWith("/chat/completions")) it else "$it/chat/completions" }
    }
}
internal object LlmAssist {
    const val VERSION = 3
    fun sources(account: Account): Map<String, String> = buildMap {
        put("name", account.displayName.orEmpty()); put("bio", account.bio.orEmpty())
        account.pinnedPosts.orEmpty().forEach { put("pinned:${it.id}", it.text) }
    }
    fun fingerprint(account: Account, config: LlmConfig): String = MessageDigest.getInstance("SHA-256")
        .digest(("$VERSION|${config.baseUrl}|${config.model}|" + sources(account).entries.joinToString() + "|" + account.pinnedPosts.orEmpty().map { it.id to it.createdAt }.toString()).toByteArray()).joinToString("") { "%02x".format(it) }
    fun needsHelp(profile: AccountProfile, venue: VenueMap): Boolean {
        val scoped = venueProfiles(listOf(profile), venue)
        val clues = venue.displayBoothClues(scoped.single().clues.filter { it.event == venue.event })
        if (clues.isEmpty()) return sources(profile.account).values.any { raw ->
            val text = BoothSyntax.normalize(raw)
            venue.vocabulary.mentions(text).any { it.event == venue.event } ||
                venue.rules.recognition.seriesTerms?.containsMatchIn(text) == true ||
                venue.vocabulary.placements(text).any { it.qualified }
        }
        return clues.any { it.editionUnspecified || it.context == ClueContext.UNCERTAIN || it.booth == null || it.day == null } ||
            MapMatching.clues(scoped, venue).isEmpty()
    }
    fun response(response: JSONObject): JSONObject {
        val choice = response.getJSONArray("choices").getJSONObject(0)
        when (choice.optString("finish_reason", "stop")) {
            "length" -> throw LlmFailure(LlmProblem.TRUNCATED)
            "content_filter" -> throw LlmFailure(LlmProblem.REFUSED)
            "stop" -> Unit
            else -> throw LlmFailure(LlmProblem.RESPONSE)
        }
        val message = choice.getJSONObject("message")
        if (!message.isNull("refusal") && message.optString("refusal").isNotBlank()) throw LlmFailure(LlmProblem.REFUSED)
        val content = message.getString("content").trim()
        val json = if (content.startsWith("```")) content.substringAfter('\n').substringBeforeLast("```").trim() else content
        return JSONObject(json)
    }
    private fun normalized(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(Regex("[\\s\\-‐‑‒–—−「」『』“”\"・]"), "")
    fun validate(result: JSONObject, account: Account, venue: VenueMap, calendar: LlmCalendar? = null): List<EventClue> {
        val rows = result.getJSONArray("locations"); require(rows.length() <= 14)
        fun editions(text: String) = venue.vocabulary.mentions(BoothSyntax.normalize(text)).map { it.event }.toSet()
        val source = sources(account)
        return (0 until rows.length()).mapNotNull { i -> runCatching {
            val row = rows.getJSONObject(i); val field = row.getString("source")
            val original = source[field] ?: error("source")
            val quote = row.getString("quote"); require(quote.isNotBlank() && quote.length <= 2000 && original.contains(quote))
            require(row.has("booth"))
            val booth = if (row.isNull("booth")) null else row.getString("booth")
            val table = booth?.let { venue.candidates(it, row.optInt("day").takeIf { value -> value in venue.days }).singleOrNull() ?: error("map") }
            if (booth != null) {
                val syntax = venue.rules.boothSyntax
                val stated = syntax?.find(BoothSyntax.normalize(quote)).orEmpty()
                val claimed = syntax?.whole(booth)
                val evidence = stated.any { hit ->
                    (claimed?.detail.isNullOrEmpty() || claimed.detail == hit.detail) &&
                        venue.sameAddress(hit.label, booth, row.optInt("day").takeIf { it in venue.days })
                }
                require(evidence || normalized(quote).contains(normalized(booth)))
            }
            else require(editions(quote).isNotEmpty() || venue.rules.recognition.seriesTerms?.containsMatchIn(BoothSyntax.normalize(quote)) == true)
            require(row.has("edition") && row.has("day"))
            val edition = if (row.isNull("edition")) null else row.getString("edition")
            val localEditions = editions(quote).ifEmpty { editions(original) }
            require(localEditions.isEmpty() || (edition != null && localEditions == setOf(edition)))
            if (edition != null) {
                require(edition == venue.event)
                if (edition !in editions(source.values.joinToString("\n"))) {
                    val evidence = row.getJSONObject("editionEvidence")
                    val proofSource = evidence.getString("source")
                    val proof = evidence.getString("quote")
                    require(proof.isNotBlank() && proof.length <= 2000)
                    require(calendar?.event == venue.event && calendar.supports(account, proofSource, proof))
                }
            }
            val day = if (row.isNull("day")) null else row.getInt("day").also { day ->
                require(row.getDouble("day") == day.toDouble() && day in venue.days && (table == null || day in table.days))
                val evidence = BoothSyntax.normalize(quote)
                val date = LocalDate.parse(venue.dates[day - 1])
                val grammar = venue.vocabulary.days
                require(day in grammar.ordinals(evidence) || day in grammar.shared(evidence) ||
                    date.dayOfWeek.value in grammar.weekdays(evidence) ||
                    venue.vocabulary.dayTerms.any { it.first == day && it.second.containsMatchIn(evidence) } ||
                    Regex("(?<![0-9])${date.monthValue}[/月]${date.dayOfMonth}(?![0-9])").containsMatchIn(evidence))
            }
            val start = original.indexOf(quote)
            EventClue(edition ?: venue.event, when(field) { "name" -> ProfileField.NAME; "bio" -> ProfileField.BIO; else -> ProfileField.PINNED_POST },
                ClueContext.DECLARED, quote, start, start + quote.length, day, booth,
                editionUnspecified = edition == null, seriesId = venue.seriesId, postId = field.removePrefix("pinned:").takeIf { field.startsWith("pinned:") })
        }.getOrNull() }.distinctBy { listOf(it.event, it.day, it.booth, it.field, it.excerpt) }
    }

    fun merge(profile: AccountProfile, venue: VenueMap, result: JSONObject, calendar: LlmCalendar? = null): AccountProfile {
        val extra = validate(result, profile.account, venue, calendar)
        val existing = venueProfiles(listOf(profile), venue).single().clues
        fun samePlace(left: EventClue, right: EventClue) = (left.event == right.event || (left.editionUnspecified && left.seriesId == venue.seriesId)) &&
            (left.day == right.day || left.day == null || right.day == null) &&
            ((left.booth == null && right.booth == null) || (left.booth != null && right.booth != null && venue.sameAddress(left.booth, right.booth, left.day ?: right.day)))
        val accepted = extra.filter { candidate -> existing.none { clue ->
            // An uncertain local parse is exactly what the AI tool may resolve. Explicit exclusions still win.
            samePlace(clue, candidate) && (clue.manual || clue.confirmed || clue.reviewed || clue.editionExcluded ||
                clue.context in setOf(ClueContext.NEGATIVE, ClueContext.HISTORICAL, ClueContext.TENTATIVE))
        } }.filterNot { candidate -> existing.any { clue ->
            samePlace(clue, candidate) && clue.day == candidate.day && clue.context == ClueContext.DECLARED &&
                (!clue.editionUnspecified || candidate.editionUnspecified) && normalized(clue.booth.orEmpty()) == normalized(candidate.booth.orEmpty())
        } }
        val retained = profile.clues.filterNot { clue ->
            accepted.any { candidate -> samePlace(clue, candidate) && !clue.manual && !clue.confirmed && !clue.reviewed &&
                (clue.context in setOf(ClueContext.MENTION, ClueContext.UNCERTAIN) || (clue.context == ClueContext.DECLARED &&
                    (clue.day == null || (clue.editionUnspecified && !candidate.editionUnspecified)))) }
        }
        return profile.copy(clues = (retained + accepted).distinct(), searchText = profile.searchText + " " + accepted.joinToString { "${it.event} ${it.day} ${it.booth}" })
    }
}
