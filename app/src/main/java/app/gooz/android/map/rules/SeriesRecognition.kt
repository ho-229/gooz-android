package app.gooz.android.map.rules

/** Optional numbered-edition and unlabelled-placement conventions shared by a series. */
@kotlinx.serialization.Serializable
data class SeriesRecognition(
    val numberPrefix: String = "",
    val numberedAliases: List<String> = emptyList(),
    val minimumDigits: Int = 1,
    val maximumDigits: Int = 3,
    val contextAliases: List<String> = emptyList(),
    val allowShortHashtag: Boolean = false,
    val seriesAliases: List<String> = emptyList(),
    val implicitAddress: Boolean = false,
    val addressLeads: List<String> = emptyList(),
    val otherEvents: List<String> = emptyList(),
) {
    init {
        require(maximumDigits in 1..9 && minimumDigits in 1..maximumDigits && numberPrefix.length <= 64)
        listOf(numberedAliases, contextAliases, seriesAliases, addressLeads, otherEvents).forEach(::validateWords)
        require(numberedAliases.isEmpty() || numberPrefix.isNotBlank())
    }

    @kotlinx.serialization.Transient
    internal val seriesTerms = literalWords(seriesAliases)
    @kotlinx.serialization.Transient
    internal val foreignTerms = otherEvents.takeIf { it.isNotEmpty() }?.let { words ->
        Regex(words.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    }
    @kotlinx.serialization.Transient
    private val numbered = numberedAliases.takeIf { it.isNotEmpty() }?.let { words ->
        val aliases = words.sortedByDescending { it.length }.joinToString("|") { word ->
            word.trim().split(Regex("\\s+")).joinToString("\\s*") { Regex.escape(it) }
        }
        Regex("(?<![a-z0-9])($aliases)\\s*-?\\s*(\\d{$minimumDigits,$maximumDigits}?)(?=day\\s*[1-7]|[1-7]日|[^a-z0-9]|$)", RegexOption.IGNORE_CASE)
    }

    internal fun numbers(text: String) = numbered?.findAll(text).orEmpty().map {
        val alias = it.groupValues[1]
        EditionMention(numberPrefix + it.groupValues[2].toInt(), it.range, it.value, contextAliases.any { w -> w.equals(alias, true) })
    }
}

internal data class EditionMention(val event: String, val range: IntRange, val value: String, val needsContext: Boolean)

/** One installed edition, or a series-only recognition vocabulary without a navigable map. */
data class EditionVocabulary(val event: String?, val series: String, val rules: EventRules, val title: String? = null, private val labels: Set<String> = emptySet()) {
    private val literals = literalWords(listOfNotNull(event, title) + rules.editionAliases)
    internal val dayTerms = rules.dayAliases.mapNotNull { (day, words) -> literalWords(words)?.let { day to it } }
    internal val days = PlacementDays(rules.recognition)

    internal val dayMarker = Regex((listOf(days.marker.pattern) + dayTerms.map { it.second.pattern }).joinToString("|"), RegexOption.IGNORE_CASE)
    private val boothPrefixes = literalWords(rules.boothPrefixes)

    internal fun placements(spelling: String): List<BoothSyntax.Hit> {
        val forms = rules.boothSyntax?.find(spelling).orEmpty()
        val prefixes = boothPrefixes ?: return forms
        val printed = prefixes.findAll(spelling).mapNotNull { prefix ->
            val offset = prefix.range.last + 1
            val tail = spelling.substring(offset).trimStart { it.isWhitespace() || it in ":：#" }
            val start = spelling.length - tail.length
            for (end in minOf(tail.length, 200) downTo 1) {
                if (end < tail.length && (tail[end].isLetterOrDigit() || tail[end] in "-_")) continue
                val label = tail.take(end).trimEnd()
                if (label in labels) return@mapNotNull BoothSyntax.Hit(prefix.range.first, start + label.length, label, "", true)
            }
            null
        }
        return (forms + printed).distinctBy { it.address to it.start }
    }

    companion object {
        fun fromEvent(data: org.json.JSONObject): EditionVocabulary {
            val rules = EventRules.parse(data, data.getJSONArray("dates").length())
            val labels = buildSet {
                if (rules.boothPrefixes.isNotEmpty()) {
                    val booths = data.getJSONArray("booths")
                    for (i in 0 until booths.length()) {
                        val booth = booths.getJSONObject(i)
                        add(BoothSyntax.normalize(booth.getString("label")))
                        booth.optJSONArray("aliases")?.let { aliases ->
                            for (j in 0 until aliases.length()) add(BoothSyntax.normalize(aliases.getString(j)))
                        }
                    }
                }
            }
            return EditionVocabulary(data.getString("editionId"), data.getString("seriesId"), rules, data.getString("title"), labels)
        }
    }

    internal fun mentions(text: String): List<EditionMention> {
        val numbers = rules.recognition.numbers(text).toList()
        if (event == null) return numbers
        val names = literals?.findAll(text).orEmpty().map { hit ->
            val number = numbers.find { it.range == hit.range }
            EditionMention(event, hit.range, hit.value, number?.needsContext == true)
        }.toList()
        return names + numbers.filter { number -> names.none { it.range == number.range } }
    }
}

internal class PlacementDays(series: SeriesRecognition) {
    private val numerals = "一二三四五六七"
    private val number = "[1-7$numerals]"
    private val leads = series.addressLeads.joinToString("|") { Regex.escape(it) }
    private val compactDay = if (leads.isEmpty()) "" else "|(?<![0-9])([1-7])日(?=[\\s_]*(?:$leads))"
    private val namedDay = series.seriesAliases.takeIf { it.isNotEmpty() }?.joinToString("|") { Regex.escape(it) }
        ?.let { "|(?:$it)\\s*([1-7])日(?![0-9目])" }.orEmpty()
    private val compactWeek = if (leads.isEmpty()) "" else "|(?<![0-9$numerals])([月火水木金土日])[\\s_]*(?=(?:$leads))"
    val ordinal = Regex("(?<![0-9])($number)\\s*日目|第\\s*($number)\\s*天|(?<![a-z])day[\\s_-]*([1-7])(?![0-9])$compactDay$namedDay", RegexOption.IGNORE_CASE)
    val weekday = Regex("([月火水木金土日])曜(?:日)?|[（(【]([月火水木金土日])[）)】]|[・·]([月火水木金土日])[・·]$compactWeek")
    val marker = Regex("${ordinal.pattern}|${weekday.pattern}", RegexOption.IGNORE_CASE)
    private val joint = Regex("($number)\\s*[・、,&と/／]\\s*($number)\\s*日目")

    fun weekdays(text: String) = weekday.findAll(text).map { match ->
        "月火水木金土日".indexOf(match.groupValues.drop(1).first(String::isNotEmpty)) + 1
    }.distinct().toList()

    private fun day(value: String) = value.toIntOrNull() ?: (numerals.indexOf(value) + 1)
    fun ordinals(text: String) = ordinal.findAll(text).map { day(it.groupValues.drop(1).first(String::isNotEmpty)) }.toList()
    fun shared(text: String) = joint.find(text)?.groupValues?.drop(1)?.map(::day).orEmpty()
}
