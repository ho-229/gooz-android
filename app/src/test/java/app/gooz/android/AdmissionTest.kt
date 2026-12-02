package app.gooz.android

import app.gooz.android.data.TourPlan
import app.gooz.android.data.VisitPriority
import app.gooz.android.data.VisitStatus
import app.gooz.android.i18n.MapTranslations
import app.gooz.android.map.*
import app.gooz.android.map.routing.RouteGeometry
import app.gooz.android.map.routing.GuideKind
import app.gooz.android.map.routing.TourLocation
import app.gooz.android.map.routing.TourPlanner
import app.gooz.android.map.routing.VenueNavigator
import org.junit.Assert.*
import org.junit.Test

class AdmissionTest {
    private val venue = fixtureVenue("c108")
    private fun asset(name: String) = fixtureDirectory("c108").resolve("$name.json").readText()
    @Test fun c109WestAdmissionConnectsEastParkingToEastHallThree() {
        val map = fixtureVenue("c109")
        val directory = fixtureDirectory("c109")
        val nav = VenueNavigator.parse(directory.resolve("navigation.json").readText(), map)
        val geometry = RouteGeometry.parse(directory.resolve("routing-draft.json").readText(), map)
        val gate = map.admissions.single { it.id == "AM_WEST" }.nodeId
        val parking = TourLocation(PlanPoint(139.7991, 35.6355), "1F")
        val route = geometry.fromLocation(nav, parking, "東ユ-17", 1, gate)
        val checkpoint = route.steps.indexOfFirst { it.to.id == gate }
        assertTrue(checkpoint > 0)
        assertTrue(route.steps.take(checkpoint).all { it.to.id in nav.publicNodes })
        assertTrue(route.steps.take(checkpoint).any { it.kind == GuideKind.FLOOR && it.to.level == "2F" })
        assertTrue(route.steps.drop(checkpoint).any { it.kind == GuideKind.FLOOR && it.to.level == "1F" })
        assertTrue(route.steps.drop(checkpoint).any { "東3ホール" in it.to.signs })
        assertEquals("東ユ-17", route.destination.id)
        assertEquals(GuideKind.BOOTH, route.steps.last().kind)
    }
    @Test fun ticketChoicePreservesManualOrderVisitsAndPrioritiesAcrossSaving() {
        val old = TourPlan("station-kokusai@ground").add("東W-48").add("西あ-01")
            .priority("東W-48", VisitPriority.MUST).status("西あ-01", VisitStatus.VISITED)
        assertNull(TourPlan.decode(old.encode()).admission(venue, 1))
        venue.admissions.forEach { admission ->
            val selected = TourPlan.decode(old.chooseAdmission(admission).encode())
            assertEquals(old.stops, selected.stops)
            assertEquals(admission, selected.admission(venue, 1))
            assertEquals(admission.nodeId, selected.entryId)
            assertFalse(selected.entryId.startsWith("station-"))
        }
        assertEquals(venue.admissions.single { it.id == "EARLY_EAST" }.nodeId, venue.admissions.single { it.id == "AM_EAST" }.nodeId)
        assertEquals(venue.admissions.single { it.id == "EARLY_WEST" }.nodeId, venue.admissions.single { it.id == "AM_WEST" }.nodeId)
        assertEquals(venue.admissions.single { it.id == "AM_WEST" }.nodeId, venue.admissions.single { it.id == "PM" }.nodeId)
    }
    @Test fun admissionRoutesReachOpenHallsAndKeepTheirFirstPointOutsideExhibitionTables() {
        val venue = fixtureVenue("c108")
        val navigator = VenueNavigator.parse(asset("navigation"), venue)
        val draft = RouteGeometry.parse(asset("routing-draft"), venue)
        val planner = TourPlanner(venue, navigator, draft)
        venue.admissions.forEach { admission ->
            val stop = if (admission.nodeId.contains("east")) "東W-48" else venue.tables.first { it.routingArea == "west1" }.id
            val path = planner.prepare(TourPlan().chooseAdmission(admission).add(stop), 1)!!.path
            assertEquals(admission.nodeId, path.route.origin.id)
            assertEquals(stop, path.route.destination.id)
            assertTrue(path.length > 0)
        }
    }
    @Test fun languagesChangeMapLabelsWithoutChangingGeometryOrBoothIdentity() {
        val original = fixtureVenue("c108")
        listOf("en", "zh", "ja").forEach { language ->
            val localizer = MapTranslations(asset("translations"), language)
            val translated = VenueMap.load { localizer.apply(fixtureDirectory("c108").resolve(it).readText()) }
            assertEquals(original.tables, translated.tables)
            assertEquals(original.bounds, translated.bounds)
            assertEquals(original.halls.map { it.polygon }, translated.halls.map { it.polygon })
            val nav = VenueNavigator.parse(localizer.apply(asset("navigation")), translated)
            assertEquals("2F", nav.byId.getValue("station-bigsight@platform").level)
            assertEquals("1F", nav.byId.getValue("station-kokusai@ground").level)
            if (language == "en") assertEquals("Entrance Hall", translated.placesById.getValue("entrance").name)
            if (language == "ja") assertEquals("エントランスホール", translated.placesById.getValue("entrance").name)
        }
    }
}
