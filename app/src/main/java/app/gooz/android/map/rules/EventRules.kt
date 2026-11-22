package app.gooz.android.map.rules

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONObject

/** Literal, edition-specific vocabulary supplied by a map author. */
data class EventRules(
    val boothSyntax: BoothSyntax? = null,
    val editionAliases: List<String> = emptyList(),
    val boothPrefixes: List<String> = emptyList(),
    val dayAliases: Map<Int, List<String>> = emptyMap(),
    val previousEditionId: String? = null,
    val recognition: SeriesRecognition = SeriesRecognition(),
    val offSeasonTerms: List<String> = emptyList(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(event: JSONObject, dayCount: Int): EventRules {
            if (!event.has("rules")) return EventRules()
            val spec = json.decodeFromString<RuleSpec>(event.getJSONObject("rules").toString())
            listOf(spec.editionAliases, spec.boothPrefixes, spec.offSeasonTerms).forEach(::validateWords)
            val days = spec.dayAliases.mapKeys { (key, words) ->
                validateWords(words)
                key.toInt().also { require(it in 1..dayCount && it.toString() == key) }
            }
            spec.previousEditionId?.let { require(it.length in 1..64 && it.isNotBlank() && it != event.getString("editionId")) }
            return EventRules(spec.boothSyntax?.let(BoothSyntax::compile), spec.editionAliases, spec.boothPrefixes,
                days, spec.previousEditionId, spec.recognition, spec.offSeasonTerms)
        }
    }
}

@Serializable
private data class RuleSpec(
    val boothSyntax: BoothSyntaxSpec? = null,
    val editionAliases: List<String> = emptyList(),
    val boothPrefixes: List<String> = emptyList(),
    val dayAliases: Map<String, List<String>> = emptyMap(),
    val previousEditionId: String? = null,
    val recognition: SeriesRecognition = SeriesRecognition(),
    val offSeasonTerms: List<String> = emptyList(),
)

internal fun validateWords(words: List<String>) {
    require(words.size <= 64 && words.all { it.isNotBlank() && it.length <= 100 })
}

// Match whole Latin words while allowing unspaced CJK text. Only literals enter these patterns.
internal fun literalWords(words: List<String>): Regex? = words.filter(String::isNotBlank).map(BoothSyntax::normalize).distinct().sortedByDescending { it.length }
    .takeIf { it.isNotEmpty() }?.joinToString("|") {
        val before = if (it.first().isAsciiWord()) "(?<![A-Za-z0-9])" else ""
        val after = if (it.last().isAsciiWord()) "(?![A-Za-z0-9])" else ""
        before + Regex.escape(it) + after
    }?.let { Regex(it, RegexOption.IGNORE_CASE) }

private fun Char.isAsciiWord() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'
