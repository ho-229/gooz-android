package app.gooz.android

import app.gooz.android.analysis.*
import org.junit.Assert.*
import org.junit.Test

class ProfileParserTest {
    @Test fun eventHashtagsAreEvidenceEvenWithoutParticipationWords() {
        listOf("#C109", "＃Ｃ１０９", "🎨 #c109 #イラスト").forEach { source ->
            val clue = parseProfile("", source).single()
            assertEquals(source, "C109", clue.event)
            assertEquals(ClueContext.MENTION, clue.context)
            assertNull(clue.booth); assertNull(clue.day)
            assertEquals(source.substring(clue.start, clue.end), clue.excerpt)
        }
        assertEquals("C109", parseProfile("画师 #C109", "").single().event)
        assertTrue(parseProfile("", "model C109").isEmpty())
        assertTrue(parseProfile("", "#FF14 player").isEmpty())
        assertTrue(parseProfile("", "https://x.com/hashtag/C109 @C109").isEmpty())
    }
    @Test fun trailingHashtagLabelsOnlyPlacementsInTheSameUnambiguousPost() {
        val source = "お品書きです！\n1日目 東A21ab\n2日目 南b15b\n#C109 #冬コミ"
        val clues = parseProfile("", "", listOf(post(source))).filter { it.booth != null }
        assertEquals(listOf("東A-21ab", "南b-15b"), clues.map { it.booth })
        assertTrue(clues.all { it.event == "C109" && !it.editionUnspecified })
        clues.forEach { assertEquals(source.substring(it.start, it.end), it.excerpt) }
        val undated = parseProfile("", "", listOf(post("西あ31ab\n#C109"))).first()
        assertEquals("西あ-31ab", undated.booth); assertNull(undated.day)
        assertEquals(ClueContext.NEGATIVE, parseProfile("", "", listOf(post("1日目 東A21ab 欠席\n#C109"))).first().context)
        val separate = parseProfile("", "", listOf(post("1日目 東A21ab"), post("#C109"))).first()
        assertTrue(separate.editionUnspecified)
        listOf("1日目 東A21ab\n#C108 #C109", "1日目 東A21ab\nコミティア\n#C109").forEach { text ->
            assertTrue(parseProfile("", "", listOf(post(text))).first().editionUnspecified)
        }
    }
    @Test fun compactDaysSeparatorsAndOfficialPlacementNotices() {
        val cases = listOf(
            Triple("画师＠C109_水曜_西2_い_12a", "西い-12a", null),
            Triple("c1093日目西1ふ02ab", "西ふ-02ab", 3),
            Triple("画师C108day2A14b", "A-14b", 2),
            Triple("火 東ネ41a", "東ネ-41a", null),
            Triple("3日西１ふ52ab", "西ふ-52ab", 3),
            Triple("C109（水） 西“け“41b", "西け-41b", null),
            Triple("画师 C109(水)２日目南1のm06b", "南m-06b", 2),
            Triple("コミックマーケット109で「水曜日 南地区 “ｑ”ブロック－02a (南１ホール)」に配置されました", "南q-02a", null),
        )
        cases.forEach { (text, booth, day) ->
            val clue = parseProfile(text, "").single()
            assertEquals(text, booth, clue.booth); assertEquals(text, day, clue.day)
            assertEquals(text.substring(clue.start, clue.end), clue.excerpt)
        }
    }

    private fun post(text: String) = app.gooz.android.data.ProfilePost("12345", text)

    @Test fun pinnedAnnouncementKeepsThreeDaysAcrossProductLines() {
        val source = "C109 冬コミ3日とも参加します！\n\nday1原神：東7-F-10b\n新刊、グッズ\n\nday2東方：東7-B-20b\n既刊、グッズ\n\nday3：西2-き-30a"
        val clues = parseProfile("", "", listOf(post(source))).filter { it.booth != null }
        assertEquals(listOf("東F-10b", "東B-20b", "西き-30a"), clues.map { it.booth })
        assertEquals(listOf(1, 2, 3), clues.map { it.day })
        assertTrue(clues.all { it.event == "C109" && it.context == ClueContext.DECLARED })
        clues.forEach { assertEquals(source.substring(it.start, it.end), it.excerpt) }
    }

    @Test fun pinnedPlacementCanWrapDateHallAndAddressOverLines() {
        val source = "C109参加します！\n\n【1日目・火曜日】\n東7ホール A21ab\n本を出します！\n\n【2日目・水曜日】\n南2ホール\nb-15ab"
        val clues = parseProfile("", "", listOf(post(source))).filter { it.booth != null }
        assertEquals(listOf("東A-21ab", "南b-15ab"), clues.map { it.booth })
        assertEquals(listOf(1, 2), clues.map { it.day })
        assertTrue(clues.all { it.event == "C109" })
        clues.forEach { assertEquals(source.substring(it.start, it.end), it.excerpt) }
        val split = parseProfile("", "", listOf(post("C109 12/31日(木曜日)西2ホール\n「あ25ab」に配置されました"))).single()
        assertEquals("西あ-25ab", split.booth)
    }

    @Test fun productDetailsAndUnrelatedFairsDoNotBecomeComiketBooths() {
        listOf(
            "C108参加します！\n新刊(R-18)\nフルカラー A4/32p\nイラスト本 B5/16p\nDL版は9月発売\nのいろ2",
            "C109参加します！\nVGGC12th 11/14(土)\nJ-21-22",
            "2026/11/14(土)\nJ-15.16",
            "AIS_05 11/3(火)\nF-31 新刊頒布",
        ).forEach { text -> assertTrue(text, parseProfile("", "", listOf(post(text))).none { it.booth != null }) }
        assertTrue(parseProfile("", "", listOf(post("C109参加します！"), post("A-21a"))).none { it.booth != null })
    }

    @Test fun inheritedPastCancelledAndOtherEventContextStaysSeparate() {
        val past = parseProfile("", "", listOf(post("C108ありがとうございました！\n1日目 東A21a"))).last()
        assertEquals(ClueContext.HISTORICAL, past.context)
        val cancelled = parseProfile("", "", listOf(post("C109不参加になりました！\n1日目 東A21a"))).last()
        assertEquals(ClueContext.NEGATIVE, cancelled.context)
        val other = parseProfile("", "", listOf(post("C109参加します！\nコミティア158のお知らせ\nA-21a")))
        assertTrue(other.none { it.booth != null })
    }

    @Test fun planningMerchandiseDoesNotMakeAConfirmedBoothTentative() {
        assertEquals(ClueContext.DECLARED, parseProfile("C109 2日目 東A21a 新刊頒布予定", "").single().context)
        assertEquals(ClueContext.TENTATIVE, parseProfile("C109 参加予定", "").single().context)
    }

    @Test fun pinnedPostsAreSeparateEvidenceNotProfileUpdates() {
        val post = app.gooz.android.data.ProfilePost("9007199254740999", "C109\n1日目 東A01a\n2日目 南a03a", java.time.Instant.parse("2026-11-01T00:00:00Z"))
        val profile = testProfile(account().copy(displayName = "画师", bio = "イラスト", pinnedPosts = listOf(post)))
        assertEquals(listOf("東A-01a", "南a-03a"), profile.clues.map { it.booth })
        assertTrue(profile.clues.all { it.field == ProfileField.PINNED_POST && it.postId == post.id && it.event == "C109" })
        assertTrue(testProfile(profile.account.copy(pinnedPosts = listOf(post.copy(text = "新刊のお知らせ")))).clues.isEmpty())
    }
    @Test fun multipleDaysKeepTheirOwnBoothsAndNegation() {
        val text = "C109 1日目 東A01a / 2日目 西あ02b / 3日目 南a03a 欠席"
        val clues = parseProfile("", text)
        assertEquals(listOf(1, 2, 3), clues.map { it.day })
        assertEquals(listOf("東A-01a", "西あ-02b", "南a-03a"), clues.map { it.booth })
        assertEquals(listOf(ClueContext.DECLARED, ClueContext.DECLARED, ClueContext.NEGATIVE), clues.map { it.context })
        clues.forEach { assertEquals(text.substring(it.start, it.end), it.excerpt) }
    }
    @Test fun consecutiveDayLinesInheritOnlyTheirEditionHeading() {
        val clues = parseProfile("", "C109\n1日目 東A01a\n二日目 西あ02b。3日目 南a03a").filter { it.booth != null }
        assertEquals(listOf("C109", "C109", "comiket"), clues.map { it.event })
        assertEquals(listOf(false, false, true), clues.map { it.editionUnspecified })
    }
    @Test fun explicitSharedAddressMakesTwoDayRecords() {
        val clues = parseProfile("C109 1・2日目 東A01a", "")
        assertEquals(setOf(1, 2), clues.map { it.day }.toSet())
        assertTrue(clues.all { it.booth == "東A-01a" && it.context == ClueContext.DECLARED })
    }
    @Test fun fullWidthBoothAndDayKeepExactOriginalEvidence() {
        val source = "🎨ﬁ画师＠Ｃ１０５ ２日目 東Ａ−０１ａ"
        val clue = parseProfile(source, "").single()
        assertEquals("C105", clue.event)
        assertEquals(2, clue.day)
        assertEquals("東A-01a", clue.booth)
        assertEquals(source.substring(clue.start, clue.end), clue.excerpt)
        assertEquals(source, clue.excerpt)
        assertEquals(ProfileField.NAME, clue.field)
    }
    @Test fun distinguishesNegativePastTentativeAndConfirmedExpressions() {
        val cases = mapOf(
            "C105不参加" to ClueContext.NEGATIVE,
            "C105落選" to ClueContext.NEGATIVE,
            "C105参加しません" to ClueContext.NEGATIVE,
            "C105参加できません" to ClueContext.NEGATIVE,
            "C105取消参加" to ClueContext.NEGATIVE,
            "FF45無法參加" to ClueContext.NEGATIVE,
            "C105ありがとうございました" to ClueContext.HISTORICAL,
            "C105参加しました" to ClueContext.HISTORICAL,
            "C105参加予定" to ClueContext.TENTATIVE,
            "C105申し込みました" to ClueContext.TENTATIVE,
            "C105参加" to ClueContext.DECLARED,
            "Comiket105 is interesting" to ClueContext.MENTION,
            "C105不参加ではありません" to ClueContext.UNCERTAIN,
            "友人がC105参加" to ClueContext.UNCERTAIN,
            "C105参加者募集中" to ClueContext.UNCERTAIN,
        )
        cases.forEach { (source, expected) -> assertEquals(source, expected, parseProfile("", source).single().context) }
    }
    @Test fun neverCombinesBoothAcrossSentencesOrFields() {
        val clues = parseProfile("C105 参加", "A-01a")
        assertNull(clues.single().booth)
        assertNull(parseProfile("", "C105参加。東A-01a").single().booth)
    }
    @Test fun distinguishesMultipleEventsWithoutSpreadingNegation() {
        val clues = parseProfile("", "C105不参加、C106参加 東B-02b")
        assertEquals(listOf("C105", "C106"), clues.map { it.event })
        assertEquals(listOf(ClueContext.NEGATIVE, ClueContext.DECLARED), clues.map { it.context })
        assertNull(clues[0].booth)
        assertEquals("東B-02b", clues[1].booth)
    }
    @Test fun ignoresUrlsHandlesProductsAndUnqualifiedGameAbbreviations() {
        listOf("https://example.test/C105参加", "@C105 参加", "FF14 player", "model C105", "abc105 参加", "summer comiket").forEach {
            assertTrue(it, parseProfile("", it).isEmpty())
        }
    }
    @Test fun explicitFfBoothIsAClueWithoutGuessingDates() {
        val clue = parseProfile("", "ＦＦ４５ 參加 A01-02").single()
        assertEquals("FF45", clue.event)
        assertEquals("A-01-02", clue.booth)
        assertNull(clue.day)
    }
    @Test fun multipleBoothsAreAmbiguousInsteadOfSelectingOne() {
        val clue = parseProfile("", "C105参加 東A-01a 西B-02b").single()
        assertEquals(ClueContext.UNCERTAIN, clue.context)
        assertNull(clue.booth)
    }
    @Test fun normalizationPreservesOffsetsAfterEmojiAndCombiningMarks() {
        val source = "🎨か\u3099。Ｃ１０５ 参加 東Ａ−０１ａ"
        val clue = parseProfile("", source).single()
        assertEquals("Ｃ１０５ 参加 東Ａ−０１ａ", clue.excerpt)
        assertEquals(source.substring(clue.start, clue.end), clue.excerpt)
    }
    @Test fun newTextReplacesOldCluesAndNormalizedSearchIncludesBooth() {
        assertTrue(testProfile(account(bio = "")).clues.isEmpty())
        assertTrue(testProfile(account()).searchText.contains("東a-01a"))
    }
}
