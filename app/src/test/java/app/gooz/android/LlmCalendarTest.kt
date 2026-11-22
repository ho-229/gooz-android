package app.gooz.android

import app.gooz.android.analysis.*
import app.gooz.android.data.*
import app.gooz.android.map.booths.MapMatching
import app.gooz.android.map.booths.displayBoothClues
import app.gooz.android.map.booths.venueProfiles
import java.time.Instant
import org.json.*
import org.junit.Assert.*
import org.junit.Test

class LlmCalendarTest {
    private val venue = fixtureVenue("c109")
    private val calendar = LlmCalendar.forVenue(venue, mapOf("C108" to listOf("2026-08-15", "2026-08-16"), "C109" to venue.dates))
    private val announcement = "冬コミ当選しました！火曜日 西あ31ab に配置されました。"
    private fun artist(text: String = announcement, date: String? = "2026-11-09T04:00:00Z") = account().copy(
        displayName = "Artist", bio = "", pinnedPosts = listOf(ProfilePost("1", text, date?.let(Instant::parse))))
    private fun result(text: String = announcement, booth: Any = "西あ31ab", day: Any = 1) = JSONObject().put("locations", JSONArray().put(
        JSONObject().put("edition", "C109").put("day", day).put("booth", booth).put("source", "pinned:1").put("quote", text)
            .put("editionEvidence", JSONObject().put("source", "pinned:1").put("quote", text))))

    @Test fun datedWinterAndPlainComiketAnnouncementsMayIdentifyTheUpcomingEdition() {
        for (text in listOf(announcement, announcement.replace("冬コミ", "コミックマーケット"))) {
            val clues = LlmAssist.validate(result(text), artist(text), venue, calendar)
            assertEquals(1, clues.size)
            assertEquals("C109", clues.single().event)
            assertFalse(clues.single().editionUnspecified)
            assertFalse(clues.single().reviewed)
            assertEquals(1, clues.single().day)
        }
        val merged = LlmAssist.merge(testProfile(artist()), venue, result(), calendar)
        assertEquals(1, venue.displayBoothClues(venueProfiles(listOf(merged), venue).single().clues).size)
        assertFalse(MapMatching.clues(listOf(merged), venue).single().needsConfirmation)
    }
    @Test fun postTimeIsNotAnAttendanceDayAndAttendanceDoesNotRequireInventingAnAddress() {
        val text = "冬コミに参加します！"
        val source = artist(text)
        val clues = LlmAssist.validate(result(text, JSONObject.NULL, JSONObject.NULL), source, venue, calendar)
        assertEquals(1, clues.size)
        assertNull(clues.single().day); assertNull(clues.single().booth)
        assertFalse(clues.single().editionUnspecified)
        assertTrue(LlmAssist.validate(result(text, JSONObject.NULL, 1), source, venue, calendar).isEmpty())
        assertTrue(MapMatching.clues(listOf(LlmAssist.merge(testProfile(source), venue, result(text, JSONObject.NULL, JSONObject.NULL), calendar)), venue).isEmpty())
    }
    @Test fun missingOldFutureOrConflictingEvidenceCannotIdentifyThisEdition() {
        listOf(null, "2025-11-09T04:00:00Z", "2026-08-16T04:00:00Z", "2026-12-29T04:00:00Z", "2027-11-09T04:00:00Z").forEach { date ->
            assertTrue("date=$date", LlmAssist.validate(result(), artist(date = date), venue, calendar).isEmpty())
        }
        listOf("来年の冬コミ", "去年の冬コミ", "夏コミ", "C108冬コミ").forEach { context ->
            val text = announcement.replace("冬コミ", context)
            assertTrue(context, LlmAssist.validate(result(text), artist(text), venue, calendar).isEmpty())
        }
        assertTrue(LlmAssist.validate(result(), artist(), venue).isEmpty())
        assertTrue(LlmAssist.validate(result(), artist(), venue, calendar.copy(previousEnd = null)).isEmpty())
        val invented = result().also { it.getJSONArray("locations").getJSONObject(0).getJSONObject("editionEvidence").put("quote", "冬コミ参加します（invented）") }
        assertTrue(LlmAssist.validate(invented, artist(), venue, calendar).isEmpty())
    }
    @Test fun batchCarriesTrustedPostDatesAndValidatesEachAccountWithItsOwnCalendar() {
        val inputs = LlmBatch.prepare(listOf(artist(), artist().copy(platformUserId = "2", pinnedPosts = listOf(ProfilePost("1", announcement)))), calendar)
        val config = LlmConfig("https://example.test/v1", "test", "test-model")
        val body = LlmBatch.request(config, inputs, venue)
        val content = JSONObject(body.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertEquals("2026-08-16", content.getJSONObject("calendar").getString("previousEditionEnd"))
        assertEquals("2026-11-09T04:00:00Z", content.getJSONArray("accounts").getJSONObject(0).getJSONObject("postDates").getString("pinned:1"))
        val response = JSONObject().put("accounts", JSONArray().put(result().put("id", "a0")).put(result().put("id", "a1")))
        assertEquals(setOf("a0"), LlmBatch.results(response, inputs, venue).keys)
        assertNotEquals(LlmAssist.fingerprint(inputs[0].account, config), LlmAssist.fingerprint(inputs[1].account, config))
    }
}
