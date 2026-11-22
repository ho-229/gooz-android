package app.gooz.android

import app.gooz.android.data.TourStop
import app.gooz.android.data.VisitPriority
import app.gooz.android.map.booths.CluePerson
import app.gooz.android.map.booths.MapClue
import app.gooz.android.map.booths.boothPersonRows
import org.junit.Assert.*
import org.junit.Test

class BoothPersonRowsTest {
    @Test fun indexedRowsPreserveRouteOrderPrecedenceAndAccountFallback() {
        val a = testProfile(account())
        val b = testProfile(account(id = "2", handle = "second"))
        val people = listOf(CluePerson(a, a.clues), CluePerson(b, b.clues))
        val clues = listOf("東W-48", "東W-47", "東W-48").map { MapClue(a, it, 1, it, "") }
        val stops = listOf(TourStop("東W-47", VisitPriority.MUST), TourStop("東W-48", VisitPriority.NORMAL))
        val priorities = mapOf(b.account.key to VisitPriority.OPTIONAL, "booth:東W-48" to VisitPriority.OPTIONAL)
        val rows = boothPersonRows(people, clues, stops, priorities)
        assertEquals(setOf("東W-48", "東W-47"), rows[0].mapped)
        assertEquals(VisitPriority.MUST, rows[0].priority)
        assertEquals(VisitPriority.OPTIONAL, rows[1].priority)
        assertTrue(rows[1].mapped.isEmpty())
        assertEquals(VisitPriority.OPTIONAL, boothPersonRows(people, clues, emptyList(), priorities)[0].priority)
    }
}
