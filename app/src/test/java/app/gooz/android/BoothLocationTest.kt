package app.gooz.android

import app.gooz.android.analysis.*
import app.gooz.android.data.BoothCorrection
import app.gooz.android.data.BoothLocation
import app.gooz.android.data.encodeBoothLocations
import app.gooz.android.map.*
import app.gooz.android.map.booths.*
import app.gooz.android.map.render.BoothAvatar
import app.gooz.android.map.render.boothAvatars
import app.gooz.android.map.routing.tourCandidates
import org.junit.Assert.*
import org.junit.Test

class BoothLocationTest {
    @Test fun genericMentionsNeverHideAnAddressOrCreateAnotherAttendanceDay() {
        val artist = profile("#C108 1日目 参加", "C108 1日目 東ア01a").let { base ->
            testProfile(base.account.copy(pinnedPosts = listOf(app.gooz.android.data.ProfilePost("post", "#C108"))))
        }
        val resolved = venueProfiles(listOf(artist), venue).single()
        val shown = cluePeople(listOf(resolved), venue, 1, "").single().clues
        assertEquals(listOf("東ア-01a"), shown.map { it.booth })
        assertTrue(cluePeople(listOf(resolved), venue, 2, "").isEmpty())
        val draft = locationDraft(resolved, venue, 1, null)
        assertEquals(listOf("東ア-01a", ""), draft.map { it.address })
        val saved = venueProfiles(listOf(artist), venue, mapOf(artist.account.key to BoothCorrection(draft, reviewed = true))).single()
        assertEquals("東ア-01a", cluePeople(listOf(saved), venue, 1, "").single().clues.single().booth)
        assertEquals(listOf("東ア-01"), MapMatching.clues(listOf(saved), venue).map { it.tableId })
    }
    @Test fun emptyReviewRemainsEditableWithoutCreatingAnAttendanceOrMapMarker() {
        val original = profile("C108 1日目 東ア01a")
        val edit = BoothCorrection(venue.days.map { BoothLocation("", it) }, app.gooz.android.data.EditionStatus.CONFIRMED, true)
        val resolved = venueProfiles(listOf(original), venue, mapOf(original.account.key to edit)).single()
        assertTrue(MapMatching.clues(listOf(resolved), venue).isEmpty())
        assertEquals(ClueContext.NEGATIVE, resolved.clues.single().context)
        assertTrue(cluePeople(listOf(resolved), venue, 1, "").single().clues.single().reviewed)
        assertTrue(locationDraft(resolved, venue, 1, edit).all { it.address.isBlank() })
        assertEquals("東ア-01a", locationDraft(venueProfiles(listOf(original), venue).single(), venue, 1, null).first().address)
    }

    @Test fun avatarReviewBadgeTracksMissingEditionAndDateAndClearsOnConfirmation() {
        fun marker(source: AccountProfile, correction: BoothCorrection? = null): BoothAvatar {
            val resolved = venueProfiles(listOf(source), venue, correction?.let { mapOf(source.account.key to it) }.orEmpty())
            return boothAvatars(MapMatching.clues(resolved, venue), venue, venue.byId.getValue("東ア-01").center).single()
        }
        val unknownEdition = profile("1日目 東ア01a")
        val before = marker(unknownEdition)
        assertTrue(before.needsConfirmation)
        assertTrue(marker(profile("C108 東ア01a")).needsConfirmation)
        assertFalse(marker(profile("C108 1日目 東ア01a")).needsConfirmation)
        val edit = BoothCorrection(listOf(BoothLocation("東ア01a", 1), BoothLocation("", 2)),
            app.gooz.android.data.EditionStatus.PENDING, reviewed = true)
        val after = marker(unknownEdition, edit)
        assertFalse(after.needsConfirmation)
        assertNotEquals(before.imageKey, after.imageKey)
        assertEquals(before.imageKey, marker(unknownEdition).imageKey)
        assertFalse(marker(profile("1日目 東ア01a", "C108 1日目 東ア01ab")).needsConfirmation)
    }
    @Test fun missingDatesRemainUnknownUntilTheUserConfirmsTheDraft() {
        val original = profile("C108 東ア01a")
        val resolved = venueProfiles(listOf(original), venue).single()
        assertEquals(original.clues, resolved.clues)
        assertEquals(listOf("", "東ア-01a"), locationDraft(resolved, venue, 2, null).map { it.address })
        venue.days.forEach { day -> assertTrue(tourCandidates(MapMatching.clues(listOf(resolved), venue), day).isEmpty()) }
        assertTrue(LlmAssist.needsHelp(original, venue))
        val edit = BoothCorrection(locationDraft(resolved, venue, 2, null), reviewed = true)
        val confirmed = venueProfiles(listOf(original), venue, mapOf(original.account.key to edit)).single()
        assertEquals(listOf(2), MapMatching.clues(listOf(confirmed), venue).map { it.day })
        assertTrue(confirmed.clues.all { it.reviewed })
    }
    @Test fun confirmingTreatsBlankDaysAsAbsentWithoutInventingAnEdition() {
        val original = profile("C108 1日目 東ア01a")
        val edit = BoothCorrection(listOf(BoothLocation("東ア01a", 1), BoothLocation("", 2)),
            app.gooz.android.data.EditionStatus.PENDING, reviewed = true)
        val resolved = venueProfiles(listOf(original), venue, mapOf(original.account.key to edit)).single()
        assertTrue(resolved.clues.all { it.reviewed && it.editionUnspecified && !it.confirmed })
        assertTrue(resolved.clues.none { it.day == 2 })
        assertTrue(cluePeople(listOf(resolved), venue, 2, "").isEmpty())
        assertTrue(tourCandidates(MapMatching.clues(listOf(resolved), venue), 2).isEmpty())
    }
    @Test fun confirmationIsRepeatableAndResetRestoresSources() {
        val original = profile("C108 1日目 東ア01a")
        val edit = BoothCorrection(listOf(BoothLocation("", 1), BoothLocation("東ア01a", 2)), reviewed = true)
        val resolved = venueProfiles(listOf(original), venue, mapOf(original.account.key to edit)).single()
        assertEquals(edit.locations, locationDraft(resolved, venue, 1, edit))
        assertEquals(resolved, venueProfiles(listOf(resolved), venue, mapOf(original.account.key to edit)).single())
        assertEquals(listOf("東ア-01"), tourCandidates(MapMatching.clues(listOf(resolved), venue), 2))
        assertTrue(org.json.JSONObject(encodeBoothLocations(mapOf(original.account.key to edit))).getJSONObject(original.account.key).getBoolean("reviewed"))
        assertEquals(original, venueProfiles(listOf(original), venue).single())
        assertEquals(original.account, resolved.account)
    }
    @Test fun correctionsPreserveEveryDaySeparately() {
        val artist = profile("C108 1日目 東ア01a / 2日目 西あ01a")
        val corrected = venueProfiles(listOf(artist), venue, mapOf(artist.account.key to BoothCorrection(listOf(
            BoothLocation("東ア02a", 1), BoothLocation("西あ02a", 2))))).single()
        assertEquals(listOf(1, 2), corrected.clues.map { it.day })
        assertEquals(listOf("東ア02a", "西あ02a"), corrected.clues.map { it.booth })
        assertTrue(corrected.clues.all { it.manual })
    }
    private val venue by lazy { fixtureVenue("c108") }
    private fun profile(name: String, bio: String = "") = testProfile(account().copy(displayName = name, bio = bio), venue.testCalendar())
    @Test fun japaneseDayAndAddressFormatsKeepOriginalEvidence() {
        val cases = listOf(
            Triple("C108二日目東ヨ49a(日曜)", "東ヨ-49a", 2),
            Triple("C108(土)南2 b-26b", "南b-26b", 1),
            Triple("C108夏コミ2日目(日)東2-ア48", "東ア-48", 2),
            Triple("c108土曜東7【C-17b】", "東C-17b", 1),
            Triple("C-108 2日目【日曜日東７Ｑ35b】", "東Q-35b", 2),
            Triple("c108·日· 東3ホ-54b", "東ホ-54b", 2),
            Triple("C108一日目（土）東ア32ab", "東ア-32ab", 1))
        cases.forEach { (text, booth, day) ->
            val clue = parseProfile(text, "", calendars = venue.testCalendar()).single()
            assertEquals(text, booth, clue.booth); assertEquals(text, day, clue.day)
            assertEquals(text.substring(clue.start, clue.end), clue.excerpt)
            assertNotNull(venue.rules.boothSyntax?.whole(booth))
        }
        assertNull(parseProfile("C108(目)東ア32ab", "").single().day)
        val uncertainDay = parseProfile("(目)東ア32ab", "").single()
        assertNull(uncertainDay.day); assertTrue(uncertainDay.editionUnspecified)
    }
    @Test fun missingEditionIsRetainedButCanMatchSelectedCalendar() {
        listOf("(土)東１ア26ab", "コミケ1日東ユ37b", "一日目東ア-31", "2日目 ク32a", "コミケ日曜西め60ab").forEach { text ->
            val original = profile(text)
            assertTrue(text, original.clues.single().editionUnspecified)
            assertEquals(venue.seriesId, original.clues.single().event)
            val resolved = venueProfiles(listOf(original), venue).single()
            assertEquals(text, "C108", resolved.clues.single().event)
            assertTrue(resolved.clues.single().editionUnspecified)
            assertEquals(original.account, resolved.account)
        }
        val saturday = venueProfiles(listOf(profile("(土)東ア26ab")), venue).single().clues.single()
        assertEquals(1, saturday.day)
        assertEquals(venue.seriesId, venueProfiles(listOf(profile("水曜東ア58a")), venue).single().clues.single().event)
        assertEquals(venue.seriesId, venueProfiles(listOf(profile("2日目東ア31", "C107 参加")), venue).single().clues.first().event)
    }
    @Test fun avoidsWeeklyScheduleOtherEventsAndConflictingDays() {
        listOf("基本(土)20:00更新", "12/13(日)コミティア158『O84a』", "A-01a").forEach { assertTrue(it, parseProfile(it, "").isEmpty()) }
        assertEquals(ClueContext.UNCERTAIN, parseProfile("C108二日目(土)東ア31", "", calendars = venue.testCalendar()).single().context)
        val conflicting = venueProfiles(listOf(profile("2日目(土)東ア31")), venue).single()
        assertEquals(venue.seriesId, conflicting.clues.single().event)
        assertTrue(MapMatching.clues(listOf(conflicting), venue).isEmpty())
    }
    @Test fun correctionSurvivesReparsingAndDoesNotChangeSourceOrOtherEdition() {
        val source = profile("C108(土)東ア32ab", "C107 2日目 東A01a")
        val corrected = venueProfiles(listOf(source), venue, mapOf(source.account.key to BoothCorrection(listOf(BoothLocation("西あ-01", 2))))).single()
        assertEquals(source.account, corrected.account)
        assertEquals(1, corrected.clues.count { it.event == "C107" })
        val clue = corrected.clues.single { it.event == "C108" && it.day == 2 }
        assertTrue(clue.manual); assertEquals("西あ-01", clue.booth)
        assertEquals(2, clue.day)
        assertEquals(setOf("東ア-32", "西あ-01"), MapMatching.clues(listOf(corrected), venue).map { it.tableId }.toSet())
        assertEquals(source.clues, venueProfiles(listOf(source), venue).single().clues)
    }
    @Test fun avatarGroupingRetainsPeopleAndPicksAvailableImage() {
        val a = profile("C108 1日目 東ア01a")
        val b = a.copy(account = a.account.copy(platformUserId = "999", avatarUrl = "https://pbs.twimg.com/profile_images/test.png"))
        val table = venue.byId.getValue("東ア-01")
        val markers = boothAvatars(MapMatching.clues(listOf(a, b), venue), venue, table.center)
        assertEquals(1, markers.size); assertEquals(2, markers.single().count)
        assertEquals(b.account.key, markers.single().account.key)
        assertTrue(boothAvatars(MapMatching.clues(listOf(a), venue), venue, PlanPoint(0.0, 0.0)).isEmpty())
    }
}
