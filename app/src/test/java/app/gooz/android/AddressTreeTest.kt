package app.gooz.android

import app.gooz.android.map.*
import org.junit.Assert.*
import org.junit.Test

class AddressTreeTest {
    @Test fun kanaAndLatinLookupsUsePrintedNumbersAndEventDays() {
        val venue = fixtureVenue("c109")
        for (query in listOf("shi 44", "SHI-044ab", "ｼ　４４", "シ44")) {
            assertEquals(query, listOf("東シ-44"), venue.findGroupAddress(query, 1).map { it.id })
        }
        assertTrue(venue.findGroupAddress("し44", 1).isEmpty())
        assertTrue(venue.findGroupAddress("shi 44", 4).isEmpty())
    }

    @Test fun exampleSupportsMixedDepthAndAnUngroupedBooth() {
        val venue = fixtureVenue("ink-fair")
        val tree = venue.addressTree
        assertEquals(listOf("north-wing", "upper-gallery"), tree.children(null, 1).map { it.id })
        assertEquals(listOf("upper-gallery"), tree.children(null, 2).map { it.id })
        assertEquals("b42", tree.booths(null, 1).single().id)
        assertEquals("print", tree.children("north-wing", 1).single().id)
        assertEquals("paper", tree.children("print", 1).single().id)
        assertEquals("n17", tree.booths("paper", 1).single().id)
        assertEquals("g05", tree.booths("upper-gallery", 1).single().id)
        assertEquals("n17", tree.members(tree.byPlace.getValue("north")).single().id)
    }

    @Test fun rejectsOrphansCyclesAndDuplicateIds() {
        fun group(id: String, parent: String?) = AddressGroup(id, parent, id, emptyList(), null)
        for (bad in listOf(listOf(group("a", "missing")), listOf(group("a", "b"), group("b", "a")),
            listOf(group("a", null), group("a", null)))) {
            assertThrows(IllegalArgumentException::class.java) { AddressTree(bad, emptyList()) }
        }
    }
}
