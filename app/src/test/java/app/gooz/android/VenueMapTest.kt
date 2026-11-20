package app.gooz.android

import app.gooz.android.analysis.AccountProfile
import app.gooz.android.analysis.ProfileParser
import app.gooz.android.data.Platform
import app.gooz.android.map.MapMatching
import app.gooz.android.map.VenueMap
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class VenueMapTest {
    private val venue = fixtureVenue("c107")

    @Test fun campusAndIndoorCoordinatesShareTokyoGeography() {
        assertEquals(10, venue.halls.size)
        assertEquals(setOf("east1", "east2", "east3"), venue.halls.filter { it.closed }.map { it.id }.toSet())
        assertEquals(2, venue.places.count { it.kind == "station" })
        assertTrue(venue.connections.all { it.level == "2F" && it.points.all(venue::contains) })
        assertFalse(venue.contains(app.gooz.android.map.PlanPoint(0.0, 0.0)))
        val east7 = venue.tables.filter { it.routingArea == "east7" }
        val east8 = venue.tables.filter { it.routingArea == "east8" }
        assertTrue(east7.map { it.center.y }.average() > east8.map { it.center.y }.average())
        assertTrue(venue.tables.all { venue.contains(it.center) && it.center.x in 139.79..139.81 && it.center.y in 35.62..35.64 })
        assertEquals("2F", venue.placesById.getValue("bridge").level)
        // Both catalogue panels must stay within their own real building, even
        // along East 7's recessed wall and East 8's sloping wall.
        venue.tables.forEach { table ->
            val polygon = venue.halls.first { it.id == table.routingArea }.polygon
            table.polygon.forEach { point ->
                var inside = false
                polygon.indices.forEach { i ->
                    val a = polygon[i]; val b = polygon[(i + 1) % polygon.size]
                    if ((a.y > point.y) != (b.y > point.y) && point.x < (b.x - a.x) * (point.y - a.y) / (b.y - a.y) + a.x) inside = !inside
                }
                assertTrue("${table.id} lies outside its building", inside)
            }
        }
    }

    @Test fun officialCoverageAndDayExceptionArePreserved() {
        assertEquals(1273, venue.tables.size)
        assertEquals(1237, venue.tables.count { 2 in it.days })
        assertEquals((1..36).toList(), venue.tables.filter { it.days == setOf(1) }.map { it.mapLabel.toInt() }.sorted())
        assertTrue(venue.tables.filter { it.days == setOf(1) }.all { it.labelGroup == "N" })
        assertNotNull(venue.byId["東X-66"])
        assertNull(venue.byId["東X-67"])
        assertNotNull(venue.byId["東Z-56"])
        assertNull(venue.byId["東Z-57"])
        assertTrue(venue.tables.all { it.polygon.all { point -> point.x.isFinite() && point.y.isFinite() } })
    }

    @Test fun identitiesNeverCollapseAcrossHallsOrLatinCase() {
        val venue = fixtureVenue("c109")
        assertEquals("東A-01", venue.resolve("Ａ−０１ａ"))
        assertEquals("南a-01", venue.resolve("a-01b"))
        assertEquals("西あ-01", venue.resolve("西「あ」01a"))
        assertNull(venue.resolve("look at A-01a please"))
        assertNotEquals(venue.resolve("東A-01"), venue.resolve("南a-01"))
    }

    @Test fun parserKeepsSouthCaseWestKanaAndOriginalEvidence() {
        listOf("C107 水曜日 南ａ01b" to "南a-01b", "C107 火曜日 西「あ」01a" to "西あ-01a",
            "C107 参加 a-01a" to "a-01a", "C107 火曜日 東7Ａ01a" to "東A-01a").forEach { (text, booth) ->
            val clue = parseProfile(text, "").single()
            assertEquals(booth, clue.booth)
            assertEquals(text, clue.excerpt)
        }
        assertEquals(2, parseProfile("C107 水曜日 南a01b", "", calendars = venue.testCalendar()).single().day)
        assertEquals(1, parseProfile("C107 1日目 火曜日 東A01a", "").single().day)
    }

    @Test fun mapUsesOnlyPositiveMatchingEventAndAvailableDay() {
        val bios = listOf("C107 2日目 東A01a", "C107 南a01a", "C106 東A01a", "C107 不参加 東A01a",
            "C107 参加予定 東A01a", "C107 友人 東A01a", "C107 2日目 東N01a", "C107 参加 A-01b")
        val profiles = bios.mapIndexed { index, bio -> testProfile(account(id = index.toString(), bio = bio)) }
        val clues = MapMatching.clues(profiles, venue)
        assertEquals(2, clues.size)
        assertEquals(listOf(2, null), clues.map { it.day })
        assertTrue(clues.all { it.tableId == "東A-01" })
    }

    @Test fun repeatedCluesCollapseButPlatformIdentitiesStaySeparate() {
        val x = account(bio = "C107 1日目 東A01a").copy(displayName = "C107 1日目 東A01a")
        val pixiv = x.copy(platform = Platform.PIXIV)
        val clues = MapMatching.clues(listOf(x, pixiv).map(::testProfile), venue)
        assertEquals(2, clues.size)
        assertEquals(2, clues.map { it.profile.account.key }.distinct().size)
    }
}
