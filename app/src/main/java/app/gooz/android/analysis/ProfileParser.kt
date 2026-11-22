package app.gooz.android.analysis

import app.gooz.android.R
import app.gooz.android.data.Account
import app.gooz.android.data.ProfilePost
import app.gooz.android.data.normalizeText
import app.gooz.android.i18n.*
import app.gooz.android.map.rules.BoothSyntax
import app.gooz.android.map.rules.EditionMention
import app.gooz.android.map.rules.EditionVocabulary
import java.util.Locale

enum class ProfileField(val label: UiText) { NAME(UiText(R.string.text_display_name)), BIO(UiText(R.string.text_bio)), PINNED_POST(UiText(R.string.pinned_post)) }
enum class ClueContext(val label: UiText) {
    DECLARED(UiText(R.string.text_participation_stated)), TENTATIVE(UiText(R.string.text_planned_applied)), NEGATIVE(UiText(R.string.text_not_attending_cancelled)),
    HISTORICAL(UiText(R.string.text_past_participation)), MENTION(UiText(R.string.text_mention_only)), UNCERTAIN(UiText(R.string.text_meaning_unclear)),
}
private val ClueContext.searchTerms: String get() = when(this) {
    ClueContext.DECLARED -> "参加 已确认 参展表述 participation stated 参加表明"
    ClueContext.TENTATIVE -> "计划 申请 计划或申请中 planned applied 予定 申込"
    ClueContext.NEGATIVE -> "不参加 取消 不参加或取消 not attending cancelled 不参加"
    ClueContext.HISTORICAL -> "过往参加 历史表述 past participation 過去の参加"
    ClueContext.MENTION -> "仅提及 mention only 言及のみ"
    ClueContext.UNCERTAIN -> "语义不确定 语意待确认 meaning unclear 意味が不明"
}

data class EventClue(
    val event: String,
    val field: ProfileField,
    val context: ClueContext,
    val excerpt: String,
    val start: Int,
    val end: Int,
    val day: Int?,
    val booth: String?,
    val ruleVersion: Int = ProfileParser.VERSION,
    val editionUnspecified: Boolean = false,
    val weekday: Int? = null,
    val manual: Boolean = false,
    val confirmed: Boolean = false,
    val editionExcluded: Boolean = false,
    val postId: String? = null,
    val reviewed: Boolean = false,
    val boothId: String? = null,
    val seriesId: String? = null,
) {
    internal val daySearchTerms get() = day?.let { "第 $it 天 第${it}天 day $it ${it}日目" }.orEmpty()
}
data class AccountProfile(val account: Account, val clues: List<EventClue>, val searchText: String) {
    companion object {
        fun create(account: Account, rules: RecognitionRules): AccountProfile {
            val clues = ProfileParser.parse(account.displayName.orEmpty(), account.bio.orEmpty(), account.pinnedPosts.orEmpty(), rules)
            return AccountProfile(account, clues, normalizeText(listOfNotNull(
                account.displayName, account.handle, account.platformUserId, account.bio, account.profileUrl,
                clues.joinToString(" ") { "${it.event} ${it.daySearchTerms} ${it.booth.orEmpty()} ${it.context.searchTerms}" },
            ).joinToString(" ")))
        }
    }
}

internal typealias EditionCalendars = Map<String, List<java.time.LocalDate>>

data class RecognitionRules(val editions: List<EditionVocabulary>, val calendars: EditionCalendars) {
    // Preferred edition first. Other editions keep their own address grammar.
    internal val series = editions.distinctBy { it.series }
    internal fun mentionsOtherSeries(text: String, owner: EditionVocabulary): Boolean =
        owner.rules.recognition.foreignTerms?.containsMatchIn(text) == true ||
            series.any { it.series != owner.series && it.rules.recognition.seriesTerms?.containsMatchIn(text) == true }

    internal data class Match(val mention: EditionMention, val vocabulary: EditionVocabulary)
    internal fun matches(text: String): List<Match> = editions.flatMap { vocabulary ->
        vocabulary.mentions(text).map { hit -> Match(hit, vocabulary) }
    }.groupBy { it.mention.range }.values.mapNotNull { candidates ->
        if (candidates.distinctBy { it.vocabulary.series }.size != 1) return@mapNotNull null
        val editions = candidates.filter { it.vocabulary.event == it.mention.event }.ifEmpty { candidates }
        editions.distinctBy { it.mention.event }.singleOrNull()
    }.sortedWith(compareBy<Match> { it.mention.range.first }.thenByDescending { it.mention.range.last })
        .fold(mutableListOf()) { result, match ->
            if (result.isEmpty() || result.last().mention.range.last < match.mention.range.first) result.add(match)
            result
        }
}

object ProfileParser {
    const val VERSION = 7
    private val links = Regex("(?:https?://|www\\.)[^\\s]+")
    private val mentions = Regex("@[a-z0-9_]+")
    private val contextWords = Regex("参加|參加|参展|參展|出展|出店|不参加|落選|落选|当選|當選|予定|申込|申し込|申请|報名|报名|攤|摊|スペース|新刊|日目|ありがとう|お疲れ|終了|完売|attend|participat|cancel|thanks|thank you")
    private val negative = Regex("不参加|不參加|不参展|不參展|不出展|不出席|不去了|不擺攤|不摆摊|不報名|不报名|不申請|不申请|(?:不能|无法|無法|不会|不會)(?:参加|參加|参展|參展)|取消|欠席|落選|落选|キャンセル|中止|辞退|参加し(?:ない|ません)|参加でき(?:ない|ません|ず)|not\\s+(?:attending|participating)|cancelled|canceled")
    private val historical = Regex("ありがとうございました|お疲れ|終了|完売|参加しました|参展过|參展過|上次|上届|上屆|去年|昨年|已结束|已結束|thank you|thanks|was at")
    private val tentative = Regex("申込|申し込|申请|申請|報名|报名|予定|検討|検讨|抽選|待公布|计划|計劃|希望|参加したい|maybe|planning")
    private val ambiguous = Regex("不参加では(?:ない|ありません)|不参加じゃない|(?:不|未)確定|未定|不是不参加|并非不参加|並非不參加|代宣|代理|友人|朋友|friend|委託|委托|参加者|參加者|参加する(?:方|人)|参加される方")
    private val declared = Regex("参加|參加|参展|參展|出展|出店|当選|當選|已确认|已確認|attending|confirmed")
    private val calendarDate = Regex("(?<![0-9])([0-9]{1,2})[/月]([0-9]{1,2})(?:日)?(?![0-9])")
    internal fun placementContext(text: String, located: Boolean, conflict: Boolean, inherited: ClueContext? = null) = when {
        conflict || ambiguous.containsMatchIn(text) -> ClueContext.UNCERTAIN
        negative.containsMatchIn(text) -> ClueContext.NEGATIVE
        historical.containsMatchIn(text) -> ClueContext.HISTORICAL
        inherited != null -> inherited
        tentative.containsMatchIn(merchandisePlan.replace(text, "")) -> ClueContext.TENTATIVE
        located || declared.containsMatchIn(text) -> ClueContext.DECLARED
        else -> ClueContext.MENTION
    }
    private val sentences = Regex("[^\\n。!?！？;；]+")
    private val unclearWeekday = Regex("[（(]目[）)]")
    private val merchandisePlan = Regex("(?:頒布|発売|発行|販売|刊行|通販|新刊|既刊|グッズ)(?:する|の)?予定")

    /** Join only placement fragments, retaining every offset into the original post. */
    private fun joinPlacementLines(text: String, mapped: MappedText, rules: RecognitionRules): String {
        val chars = text.toCharArray()
        val lines = Regex("[^\\n]+").findAll(text).filter { it.value.isNotBlank() }.toList()
        lines.zipWithNext().forEach { (before, after) ->
            val next = mapped.spelling(after.value, after.range.first).trimStart { it.isWhitespace() || it in "\"“「『【[" }
            if (rules.editions.any { vocabulary ->
                val syntax = vocabulary.rules.boothSyntax
                before.value.length <= 180 && after.value.length <= 180 &&
                vocabulary.placements(mapped.spelling(before.value, before.range.first)).isEmpty() &&
                (vocabulary.dayMarker.containsMatchIn(before.value) || syntax?.endsInPrefix(before.value) == true) &&
                (vocabulary.placements(next).firstOrNull()?.start == 0 || syntax?.endsInPrefix(next) == true) &&
                rules.matches(after.value).isEmpty() && !rules.mentionsOtherSeries(after.value, vocabulary) }) {
                for (i in before.range.last + 1 until after.range.first) chars[i] = ' '
            }
        }
        return String(chars)
    }

    private fun acceptsPlacement(vocabulary: EditionVocabulary, sentence: String, spelling: String,
        field: ProfileField, inheritsEdition: Boolean): Boolean {
        val spec = vocabulary.rules.recognition
        val addresses = vocabulary.placements(spelling)
        if (addresses.isEmpty()) return false
        val qualified = addresses.any { it.qualified }
        val standalone = addresses.singleOrNull()?.let { hit ->
            sentence.take(hit.start).all { it.isWhitespace() || it in "\"“「『【[" } &&
                sentence.drop(hit.end).trimStart { it.isWhitespace() || it in "\"“”」』】]" }.let {
                    it.isEmpty() || it.startsWith("です") || it.startsWith("に配置") || it.startsWith("にて")
                }
        } == true
        return vocabulary.days.ordinal.containsMatchIn(sentence) || vocabulary.dayTerms.any { it.second.containsMatchIn(sentence) } ||
                (vocabulary.days.weekday.containsMatchIn(sentence) && (field != ProfileField.PINNED_POST || qualified)) ||
                spec.seriesTerms?.containsMatchIn(sentence) == true || (inheritsEdition && (qualified || standalone)) ||
                (qualified && unclearWeekday.containsMatchIn(sentence))
    }

    fun parse(name: String, bio: String, pinnedPosts: List<ProfilePost> = emptyList(), rules: RecognitionRules): List<EventClue> =
        parseField(name, ProfileField.NAME, rules) + parseField(bio, ProfileField.BIO, rules) + pinnedPosts.flatMap { post ->
            parseField(post.text, ProfileField.PINNED_POST, rules).map { it.copy(postId = post.id) }
        }

    private fun parseField(source: String, field: ProfileField, rules: RecognitionRules): List<EventClue> {
        if (source.isBlank()) return emptyList()
        val mapped = MappedText(source)
        val chars = mapped.text.toCharArray()
        links.findAll(mapped.text).forEach { match -> match.range.forEach { chars[it] = ' ' } }
        if (field != ProfileField.NAME) mentions.findAll(mapped.text).forEach { match -> match.range.forEach { chars[it] = ' ' } }
        val text = if (field == ProfileField.PINNED_POST) joinPlacementLines(String(chars), mapped, rules) else String(chars)
        val postTag = if (field == ProfileField.PINNED_POST) {
            val events = rules.matches(text)
            events.firstOrNull { text.getOrNull(it.mention.range.first - 1) == '#' }?.takeIf { tag ->
                events.all { it.mention.event == tag.mention.event && it.vocabulary.series == tag.vocabulary.series } &&
                    !rules.mentionsOtherSeries(text, tag.vocabulary)
            }
        } else null
        val results = mutableListOf<EventClue>()
        var heading: RecognitionRules.Match? = null
        var headingEnd = 0
        var headingRisk: ClueContext? = null
        var previousEnd = 0
        for (sentence in sentences.findAll(text)) {
            // Only a consecutive day-address line can inherit an edition heading.
            if (field != ProfileField.PINNED_POST && text.substring(previousEnd, sentence.range.first).any { !it.isWhitespace() }) heading = null
            if (sentence.range.first - headingEnd > 1200 || heading?.let { rules.mentionsOtherSeries(sentence.value, it.vocabulary) } == true) heading = null
            val numbered = rules.matches(sentence.value)
            val spelling = mapped.spelling(sentence.value, sentence.range.first)
            val inherited = heading?.takeIf { field == ProfileField.PINNED_POST ||
                it.vocabulary.dayMarker.find(sentence.value)?.range?.first == sentence.value.indexOfFirst { ch -> !ch.isWhitespace() } }
                ?: postTag?.takeIf { kotlin.math.abs(it.mention.range.first - sentence.range.first) <= 1200 }
            val implicit = if (numbered.isNotEmpty()) null else {
                val candidates = inherited?.let { listOf(it.vocabulary) } ?: rules.series.filter { it.rules.recognition.implicitAddress }
                candidates.singleOrNull { !rules.mentionsOtherSeries(sentence.value, it) &&
                    acceptsPlacement(it, sentence.value, spelling, field, inherited != null) }
            }
            val bare = implicit != null
            val matches = if (implicit == null) numbered else listOf(RecognitionRules.Match(
                EditionMention(inherited?.mention?.event ?: implicit.series, 0 until 0, "", false), implicit))
            for ((index, reference) in matches.withIndex()) {
                val (match, vocabulary) = reference
                val event = match.event
                val dayMarker = vocabulary.dayMarker
                val clauseStart = sentence.range.first + if (index == 0) 0 else match.range.first
                val clauseEnd = sentence.range.first + (matches.getOrNull(index + 1)?.mention?.range?.first ?: sentence.value.length)
                val whole = text.substring(clauseStart, clauseEnd)
                val eventStart = sentence.range.first + match.range.first - clauseStart
                val withoutEdition = whole.replaceRange(eventStart, eventStart + match.value.length, " ".repeat(match.value.length))
                val markers = dayMarker.findAll(withoutEdition).map { it.range.first }.toList()
                val cuts = listOf(0) + markers.drop(1) + listOf(whole.length)
                val ranges = cuts.zipWithNext()
                // Split only when each day has its own booth; otherwise keep ambiguity intact.
                val parts = if (markers.size > 1 && ranges.all { (a, b) -> vocabulary.placements(mapped.spelling(withoutEdition.substring(a, b), clauseStart + a)).isNotEmpty() }) ranges
                    else listOf(0 to whole.length)
                for ((a, b) in parts) {
                    val start = clauseStart + a
                    val end = clauseStart + b
                    val clause = whole.substring(a, b)
                    val withoutEvent = withoutEdition.substring(a, b)
                    // Mask day tokens without shifting source offsets.
                    val boothText = dayMarker.replace(withoutEvent) { " ".repeat(it.value.length) }
                    val booths = vocabulary.placements(mapped.spelling(boothText, start)).map { it.address }.distinct()
                    val joint = vocabulary.days.shared(withoutEvent)
                    val weekdays = vocabulary.days.weekdays(withoutEvent)
                    val calendarDays = rules.calendars[event].orEmpty().mapIndexedNotNull { index, date ->
                        (index + 1).takeIf { date.dayOfWeek.value in weekdays || calendarDate.findAll(withoutEvent).any {
                            it.groupValues[1].toInt() == date.monthValue && it.groupValues[2].toInt() == date.dayOfMonth
                        } }
                    }
                    val namedDays = vocabulary.dayTerms.filter { it.second.containsMatchIn(withoutEvent) }.map { it.first }
                    val uniqueDays = (vocabulary.days.ordinals(withoutEvent) + calendarDays + namedDays + joint).distinct()
                    val sharedDays = booths.size == 1 && joint.size == 2
                    val hashtag = vocabulary.rules.recognition.allowShortHashtag && text.getOrNull(sentence.range.first + match.range.first - 1) == '#'
                    if (match.needsContext && !hashtag && !contextWords.containsMatchIn(clause) && booths.isEmpty()
                        && !(field == ProfileField.NAME && clause.contains("@${match.value}"))) continue
                    val booth = booths.singleOrNull()
                    val conflict = booths.size > 1 || (uniqueDays.size > 1 && !sharedDays) || weekdays.size > 1
                    val context = placementContext(clause, booth != null, conflict, headingRisk.takeIf { bare && inherited == heading })
                    val rawStart = mapped.starts[start]
                    val rawEnd = mapped.ends[end - 1]
                    for (day in if (sharedDays) uniqueDays else listOf(uniqueDays.singleOrNull()))
                        results += EventClue(event, field, context, source.substring(rawStart, rawEnd), rawStart, rawEnd, day, booth, editionUnspecified = bare && inherited == null, weekday = weekdays.singleOrNull(), seriesId = vocabulary.series)
                }
            }
            if (numbered.size == 1) {
                heading = numbered.single()
                headingEnd = sentence.range.last + 1
                headingRisk = when {
                    ambiguous.containsMatchIn(sentence.value) -> ClueContext.UNCERTAIN
                    negative.containsMatchIn(sentence.value) -> ClueContext.NEGATIVE
                    historical.containsMatchIn(sentence.value) -> ClueContext.HISTORICAL
                    else -> null
                }
            } else if (!bare && (field != ProfileField.PINNED_POST || numbered.isNotEmpty())) heading = null
            previousEnd = sentence.range.last + 1
        }
        return results
    }

    /** Map each normalized UTF-16 unit back to its original grapheme-like cluster. */
    private class MappedText(source: String) {
        val starts = mutableListOf<Int>()
        val ends = mutableListOf<Int>()
        val text: String
        private val originalCase = StringBuilder()
        fun spelling(masked: String, offset: Int): String = buildString(masked.length) {
            masked.forEachIndexed { index, char -> append(if (char == ' ') char else originalCase[offset + index]) }
        }
        init {
            val output = StringBuilder()
            var offset = 0
            while (offset < source.length) {
                val start = offset
                offset += Character.charCount(source.codePointAt(offset))
                while (offset < source.length) {
                    val point = source.codePointAt(offset)
                    val type = Character.getType(point)
                    if (type !in setOf(Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt()) && point !in 0xFF9E..0xFF9F) break
                    offset += Character.charCount(point)
                }
                val normalized = BoothSyntax.normalize(source.substring(start, offset))
                val folded = normalized.lowercase(Locale.ROOT)
                originalCase.append(if (normalized.length == folded.length) normalized else folded)
                for (character in folded) {
                    output.append(character)
                    starts += start
                    ends += offset
                }
            }
            text = output.toString()
        }
    }
}
