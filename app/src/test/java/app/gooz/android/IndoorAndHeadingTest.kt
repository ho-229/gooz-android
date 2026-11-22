package app.gooz.android

import app.gooz.android.map.*
import app.gooz.android.map.position.headingFromScreenMatrix
import app.gooz.android.map.position.smoothHeading
import app.gooz.android.map.routing.GuideKind
import app.gooz.android.map.routing.GuideSession
import app.gooz.android.map.routing.VenueNavigator
import org.junit.Assert.*
import org.junit.Test

class IndoorAndHeadingTest {
    private val venue = fixtureVenue("c107")
    private val navigator = VenueNavigator.parse(fixtureDirectory("c107").resolve("navigation.json").readText(), venue)
    private val indoor = IndoorCatalog.parse(fixtureDirectory("c107").resolve("indoor.json").readText(), venue, navigator)

    @Test fun floorsAppearOnlyInNearbyMultilevelBuildingsAtIndoorZoom() {
        val south = venue.placesById.getValue("south").point
        assertNull(indoor.focused(south, 16.9))
        assertEquals("south", indoor.focused(south, 17.2)?.id)
        assertEquals("west", indoor.focused(venue.placesById.getValue("atrium").point, 18.0)?.id)
        assertNull(indoor.focused(venue.placesById.getValue("east7").point, 20.0))
        assertNull(indoor.focused(venue.placesById.getValue("station-kokusai").point, 18.0))
    }

    @Test fun floorBrowsingOverridesOnlyThatBuildingAndNeverChangesThePosition() {
        val south = indoor.buildings.first { it.id == "south" }
        val west = indoor.buildings.first { it.id == "west" }
        assertEquals("4F", indoor.level(south, "south", "4F", "1F"))
        assertEquals("1F", indoor.level(west, "south", "4F", "1F"))
        assertEquals("2F", indoor.level(south, null, null, "2F"))
        assertEquals("1F", indoor.level(south, null, null, "8F"))
    }

    @Test fun transferMarkersRepresentDirectionAndConnectedLevels() {
        assertEquals("up", indoor.transfers.first { it.id == "south@1F" }.direction)
        assertEquals("down", indoor.transfers.first { it.id == "south@4F" }.direction)
        val landing = indoor.transfers.first { it.id == "south-lobby@2F" }
        assertEquals("both", landing.direction)
        assertEquals(listOf("1F", "4F"), landing.targets)
        assertTrue(indoor.transfers.all { venue.contains(it.point) })
    }

    @Test fun transferMarkersOnlyBelongToTheVisibleRouteAndClearWhenItEnds() {
        val session = GuideSession().begin("south", 1, "south@4F").chooseOrigin("south@1F")
        val route = navigator.plan(venue, session).route!!
        assertTrue(indoor.routeTransfers(null, "1F").isEmpty())
        assertEquals(listOf("south@1F"), indoor.routeTransfers(route, "1F").map { it.id })
        assertEquals(listOf("4F"), indoor.routeTransfers(route, "1F").single().targets)
        assertEquals(listOf("south@4F"), indoor.routeTransfers(route, "4F").map { it.id })
        assertTrue(indoor.routeTransfers(route, "2F").isEmpty())
        assertTrue(indoor.routeTransfers(route.copy(steps = emptyList()), "1F").isEmpty())
    }

    @Test fun transferMarkersKeepFacilityCoordinatesWhenRouteGeometryChanges() {
        val session = GuideSession().begin("south", 1, "south@4F").chooseOrigin("south@1F")
        val original = navigator.plan(venue, session).route!!
        val from = PlanPoint(139.79, 35.63)
        val to = PlanPoint(139.7901, 35.6301)
        val route = original.copy(steps = original.steps.map {
            if (it.kind == GuideKind.FLOOR) it.copy(geometry = listOf(from, to)) else it
        })
        assertEquals(indoor.transfers.single { it.id == "south@1F" }.point, indoor.routeTransfers(route, "1F").single().point)
        assertEquals(indoor.transfers.single { it.id == "south@4F" }.point, indoor.routeTransfers(route, "4F").single().point)
    }

    @Test fun headingSmoothingCrossesNorthViaShortestRotation() {
        val forward = smoothHeading(359.0, 1.0, .1)
        assertTrue(forward > 359 || forward < 1)
        val reverse = smoothHeading(1.0, 359.0, .1)
        assertTrue(reverse > 359 || reverse < 1)
        assertEquals(90.0, smoothHeading(null, 450.0, .1), .001)
    }

    @Test fun flatAndUprightPhoneHeadingUsesScreenFacingDirection() {
        assertEquals(0.0, headingFromScreenMatrix(floatArrayOf(1f,0f,0f, 0f,1f,0f, 0f,0f,1f))!!, .001)
        assertEquals(90.0, headingFromScreenMatrix(floatArrayOf(0f,1f,0f, -1f,0f,0f, 0f,0f,1f))!!, .001)
        assertEquals(0.0, headingFromScreenMatrix(floatArrayOf(1f,0f,0f, 0f,0f,-1f, 0f,1f,0f))!!, .001)
        assertNull(headingFromScreenMatrix(FloatArray(9)))
    }
}
