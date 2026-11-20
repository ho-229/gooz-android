package app.gooz.android

import app.gooz.android.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UserBackupTest {
    @Test fun transfersAnnotationsAcrossEditionsWithOrWithoutTheirMaps() {
        val artist = account()
        val id = "hall-a-desk-17"
        val plan = TourPlan(entryId = "west", admissionId = "early", stops = listOf(
            TourStop(id, VisitPriority.MUST, VisitStatus.VISITED), TourStop("desk-2")))
        val corrections = mapOf(artist.key to BoothCorrection(
            listOf(BoothLocation("A17", 2, id)), EditionStatus.CONFIRMED, reviewed = true))
        val history = TourHistory(past = listOf(plan.stops.reversed()))
        val prefs = mapOf("ink-spring-2" to plan.encode(), "ink-spring-2-history" to history.encode(),
            "ink-spring-2-clue-priorities" to JSONObject().put(artist.key, "MUST").toString(),
            "ink-spring-booth-locations-by-day" to encodeBoothLocations(corrections),
            "C109-1" to TourPlan().encode(), "ink-spring-browser-edits" to "{}")
        val bytes = UserBackup.capture(listOf(artist), prefs).encode()
        val restored = UserBackup.read(bytes.inputStream())
        assertEquals(listOf(artist), restored.accounts)
        val storage = restored.preferences()
        assertEquals(prefs.keys - "ink-spring-browser-edits", storage.keys)
        assertEquals(plan, TourPlan.decode(storage.getValue("ink-spring-2")))
        assertEquals(history, TourHistory.decode(storage.getValue("ink-spring-2-history")))
        assertEquals(corrections, decodeBoothLocations(storage.getValue("ink-spring-booth-locations-by-day")))
        assertEquals("MUST", JSONObject(storage.getValue("ink-spring-2-clue-priorities")).getString(artist.key))
        assertThrows(ImportException::class.java) { AccountJson.read(bytes.inputStream()) }
    }

    @Test fun pendingLocationFromAnEarlierInstallSurvivesBackup() {
        val local = """{"x:id:42":{"locations":[{"address":"A17","day":1}]}}"""
        val restored = UserBackup.capture(emptyList(), mapOf("夏の展示-booth-locations-by-day" to local))
        val corrections = decodeBoothLocations(restored.preferences().getValue("夏の展示-booth-locations-by-day"))
        assertEquals(BoothCorrection(listOf(BoothLocation("A17", 1))), corrections["x:id:42"])
    }

    @Test fun legacyUndoSnapshotIsRestoredAndExportedAsAnArray() {
        val plan = TourPlan().add("desk")
        val oldHistory = JSONObject().put("past", org.json.JSONArray().put(plan.encode()))
            .put("future", org.json.JSONArray())
        val backup = UserBackup.capture(emptyList(), mapOf("one-1-history" to oldHistory.toString()))
        val root = JSONObject(backup.encode().decodeToString())
        val day = root.getJSONObject("editions").getJSONObject("one").getJSONObject("days").getJSONObject("1")
        assertEquals("desk", day.getJSONObject("history").getJSONArray("past").getJSONArray(0).getJSONObject(0).getString("id"))
        day.put("history", oldHistory)
        val restored = UserBackup.read(root.toString().byteInputStream()).preferences().getValue("one-1-history")
        assertEquals(listOf(plan.stops), TourHistory.decode(restored).past)
    }

    @Test fun validatesEntireBackupBeforeRestoreAndAcceptsAnEmptyList() {
        val backup = UserBackup.capture(emptyList(), mapOf("one-1" to TourPlan().add("desk").encode()))
        assertTrue(UserBackup.read(backup.encode().inputStream()).accounts.isEmpty())
        val bad = JSONObject(backup.encode().decodeToString())
        bad.getJSONObject("editions").getJSONObject("one").getJSONObject("days").getJSONObject("1")
            .getJSONObject("plan").getJSONArray("stops").getJSONObject(0).put("status", "INVALID")
        assertThrows(Exception::class.java) { UserBackup.read(bad.toString().byteInputStream()) }
        assertThrows(Exception::class.java) { UserBackup.read(AccountJson.encode(emptyList()).byteInputStream()) }
    }
}
