package app.gooz.android

import app.gooz.android.analysis.*
import app.gooz.android.data.*
import app.gooz.android.map.booths.*
import java.io.File
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class EventEditsTest {
    private val venue = fixtureVenue("c109")
    private val now = Instant.parse("2026-11-16T12:00:00Z")
    private fun artist(name: String, pinned: String) = testProfile(account().copy(displayName = name,
        bio = "", pinnedPosts = listOf(ProfilePost("123", pinned))))

    @Test fun combinesScreenshotLocationsButRetainsAllEvidenceAndConflicts() {
        val pairs = listOf("C109火曜西あ31" to "C109 1日目 西あ31ab", "3日目西さ18a" to "C109 3日目 西さ18a", "木西1ひ28b" to "木曜日 西ひ28b")
        pairs.forEach { (name, pin) ->
            val clues = venueProfiles(listOf(artist(name, pin)), venue).single().clues
            assertEquals(2, clues.size)
            assertEquals(1, venue.displayBoothClues(clues).size)
        }
        val explicit = venueProfiles(listOf(artist("3日目西さ18a", "C109 3日目 西さ18a")), venue).single().clues
        assertFalse(venue.displayBoothClues(explicit).single().editionUnspecified)
        assertEquals("西あ-31ab", venue.displayBoothClues(venueProfiles(listOf(artist("C109火曜西あ31", "C109 1日目 西あ31ab")), venue).single().clues).single().booth)
        val a = explicit.first()
        assertEquals(2, venue.displayBoothClues(listOf(a, a.copy(day = 2))).size)
        assertEquals(2, venue.displayBoothClues(listOf(a, a.copy(booth = "西さ-18b"))).size)
    }

    @Test fun oneEditionDecisionAppliesToAllDaysAndPreservesSourceEvidence() {
        val profile = artist("1日目 西あ31a", "3日目 西さ18a")
        val original = venueProfiles(listOf(profile), venue).single()
        val edits = BoothCorrection(status = EditionStatus.CONFIRMED)
        val confirmed = venueProfiles(listOf(profile), venue, mapOf(profile.account.key to edits)).single()
        assertFalse(confirmed.clues.single { it.day == 1 }.editionUnspecified)
        assertFalse(confirmed.clues.single { it.day == 3 }.editionUnspecified)
        assertEquals(original.clues.map { it.excerpt }.toSet(), confirmed.clues.map { it.excerpt }.toSet())
        assertEquals(EditionStatus.CONFIRMED, editionStatus(confirmed, venue, edits))

        val excludedRows = edits.copy(status = EditionStatus.EXCLUDED)
        val excluded = venueProfiles(listOf(profile), venue, mapOf(profile.account.key to excludedRows)).single()
        assertTrue(excluded.clues.single { it.day == 1 }.editionExcluded)
        assertTrue(MapMatching.clues(listOf(excluded), venue).isEmpty())
        assertEquals(EditionStatus.EXCLUDED, editionStatus(excluded, venue, excludedRows))
        val pending = venueProfiles(listOf(profile), venue, mapOf(profile.account.key to edits.copy(status = EditionStatus.PENDING))).single()
        assertTrue(pending.clues.all { it.editionUnspecified })
        assertEquals(2, MapMatching.clues(listOf(pending), venue).size)
    }

    @Test fun browserEditionExclusionNeedsNoAddressAndCoversEveryDay() {
        val base = artist("1日目 西あ31a", "3日目 西さ18a").account.copy(eventEdits = mapOf("C109" to
            EventEdit(edition = Edit(now, EditionStatus.EXCLUDED))))
        val loaded = AccountJson.decode(AccountJson.encode(listOf(base))).single()
        assertEquals(base.eventEdits, loaded.eventEdits)
        val profile = testProfile(loaded)
        val result = applyBrowserEdits(listOf(profile), venue, 1, emptyMap(), emptyMap(), TourPlan(), emptyMap())
        val resolved = venueProfiles(listOf(profile), venue, result.locations).single()
        assertTrue(MapMatching.clues(listOf(resolved), venue).isEmpty())
        assertEquals(2, resolved.clues.size)
    }

    @Test fun editingAddressesDoesNotConfirmEditionAndAnEmptyDayClearsOnlyThatDate() {
        val profile = artist("1日目 西あ31a", "3日目 西さ18a")
        val correction = BoothCorrection(listOf(BoothLocation("西あ32a", 1)))
        val changed = venueProfiles(listOf(profile), venue, mapOf(profile.account.key to correction)).single()
        assertTrue(changed.clues.all { it.editionUnspecified })
        assertEquals(EditionStatus.PENDING, editionStatus(changed, venue, correction))
        val cleared = venueProfiles(listOf(profile), venue, mapOf(profile.account.key to
            correction.copy(locations = correction.locations + BoothLocation("", 3), status = EditionStatus.CONFIRMED))).single()
        assertEquals(listOf(1), MapMatching.clues(listOf(cleared), venue).map { it.day })
        assertFalse(cleared.clues.single().editionUnspecified)
        assertEquals("3日目 西さ18a", cleared.account.pinnedPosts!!.single().text)
    }

    @Test fun editionOnlyImportDoesNotReplaceLocalAddressesAndResetRestoresInference() {
        val profile = artist("1日目 西あ31a", "3日目 西さ18a")
        val local = mapOf(profile.account.key to BoothCorrection(listOf(BoothLocation("西あ32a", 1))))
        val account = profile.account.copy(eventEdits = mapOf("C109" to EventEdit(edition = Edit(now, EditionStatus.CONFIRMED))))
        val applied = applyBrowserEdits(listOf(testProfile(account)), venue, 1, local, emptyMap(), TourPlan(), emptyMap())
        assertEquals(local[account.key]!!.locations, applied.locations[account.key]!!.locations)
        assertEquals(EditionStatus.CONFIRMED, applied.locations[account.key]!!.status)
        val reset = account.copy(eventEdits = mapOf("C109" to EventEdit(locations = Edit(now.plusSeconds(1), null), edition = Edit(now.plusSeconds(1), null))))
        val restored = applyBrowserEdits(listOf(testProfile(reset)), venue, 1, applied.locations, emptyMap(), TourPlan(), applied.applied)
        assertEquals(BoothCorrection(), restored.locations[account.key])
        assertEquals(venueProfiles(listOf(profile), venue), venueProfiles(listOf(profile), venue, restored.locations))
    }

    @Test fun editingAnotherBrowserDayDoesNotUndoALocalEditionDecision() {
        val oldRow = EventLocation("西あ31a", 1, now)
        val base = account().copy(eventEdits = mapOf("C109" to EventEdit(Edit(now, listOf(oldRow)), edition = Edit(now, EditionStatus.CONFIRMED))))
        val first = applyBrowserEdits(listOf(testProfile(base)), venue, 1, emptyMap(), emptyMap(), TourPlan(), emptyMap())
        val local = mapOf(base.key to BoothCorrection(listOf(BoothLocation("西あ32a", 1)), EditionStatus.EXCLUDED))
        val later = base.copy(eventEdits = mapOf("C109" to EventEdit(Edit(now.plusSeconds(10), listOf(oldRow,
            EventLocation("西さ18a", 3, now.plusSeconds(10)))), edition = Edit(now, EditionStatus.CONFIRMED))))
        val applied = applyBrowserEdits(listOf(testProfile(later)), venue, 3, local, emptyMap(), TourPlan(), first.applied)
        assertEquals(EditionStatus.EXCLUDED, applied.locations[base.key]!!.status)
        assertEquals("西あ32a", applied.locations[base.key]!!.locations.first().address)
        assertEquals(3, applied.locations[base.key]!!.locations.last().day)
    }

    @Test fun browserEditsRoundTripAndApplyOnlyOnceWithoutReorderingTour() {
        val base = account().copy(eventEdits = mapOf("C109" to EventEdit(Edit(now, listOf(EventLocation("西あ31ab", 1), EventLocation("西さ18a", 3))), mapOf(1 to Edit(now, "MUST")))))
        val loaded = AccountJson.decode(AccountJson.encode(listOf(base))).single()
        assertEquals(base, loaded)
        val profile = testProfile(loaded)
        val tour = TourPlan(stops = listOf(TourStop("西さ-18"), TourStop("西あ-31")))
        val first = applyBrowserEdits(listOf(profile), venue, 1, emptyMap(), emptyMap(), tour, emptyMap())
        assertEquals(2, first.locations[base.key]!!.locations.size)
        assertEquals(VisitPriority.MUST, first.priorities[base.key])
        assertEquals(tour.stops.map { it.tableId }, first.tour.stops.map { it.tableId })
        assertEquals(VisitPriority.MUST, first.tour.stops.last().priority)
        val local = mapOf(base.key to VisitPriority.OPTIONAL)
        val repeated = applyBrowserEdits(listOf(profile), venue, 1, first.locations, local, first.tour, first.applied)
        assertEquals(local, repeated.priorities)
        val refresh = base.copy(lastSeenAt = base.lastSeenAt.plusSeconds(1), eventEdits = emptyMap())
        assertEquals(base.eventEdits, AccountMerger.merge(listOf(base), listOf(refresh)).accounts.single().eventEdits)
    }

    @Test fun actualBrowserEditorPayloadImportsWithIndependentDaysAndRejectsMalformedAnnotations() {
        // Synthetic account saved by the browser UI harness, not a hand-written Android export.
        val payload = File("src/test/resources/browser-event-edits.json").readText()
        val profile = testProfile(AccountJson.decode(payload).single())
        val first = applyBrowserEdits(listOf(profile), venue, 1, emptyMap(), emptyMap(), TourPlan(), emptyMap())
        assertEquals(EditionStatus.CONFIRMED, first.locations[profile.account.key]!!.status)
        assertEquals(VisitPriority.MUST, first.priorities["booth:西あ-31"])
        val third = applyBrowserEdits(listOf(profile), venue, 3, first.locations, emptyMap(), TourPlan(), first.applied)
        assertEquals(VisitPriority.OPTIONAL, third.priorities["booth:西さ-18"])
        assertEquals(2, third.locations[profile.account.key]!!.locations.size)
        fun decodeEdits(edits: String) {
            val file = org.json.JSONObject(AccountJson.encode(listOf(profile.account)))
            file.getJSONArray("accounts").getJSONObject(0).put("eventEdits", org.json.JSONObject(edits))
            AccountJson.decode(file.toString())
        }
        assertThrows(ImportException::class.java) {
            decodeEdits("""{"C109":{"locations":false}}""")
        }
        assertThrows(ImportException::class.java) {
            decodeEdits("""{"C109":{"locations":{"updatedAt":"2026-11-16T12:00:00Z","value":[{"address":"西あ31ab","day":1.5}]}}}""")
        }
    }
}
