package app.gooz.android

import app.gooz.android.map.*
import app.gooz.android.map.position.LandmarkAlignment
import app.gooz.android.map.routing.bearingTo
import app.gooz.android.map.routing.distanceTo
import org.junit.Assert.*
import org.junit.Test

class LandmarkAlignmentTest {
    private val origin = PlanPoint(139.79, 35.63)
    private val north = PlanPoint(origin.x, origin.y + 10.0 / 111320.0)

    @Test fun calibratesTranslationAndYawWithoutScalingWalkingDistance() {
        val alignment = LandmarkAlignment.from(origin, north, 8.0, -3.0, 18.2, -3.0)!!
        assertEquals(origin, alignment.project(8.0, -3.0))
        assertTrue(alignment.project(18.0, -3.0).distanceTo(north) < .01)
        val east = alignment.project(8.0, 2.0)
        assertEquals(90.0, origin.bearingTo(east), .01)
        assertEquals(5.0, origin.distanceTo(east), .01)
    }

    @Test fun cameraFacingEastMapsForwardMotionToEast() {
        val alignment = LandmarkAlignment.withHeading(origin, 2.0, 3.0, 0.0, -1.0, 90.0)!!
        val moved = alignment.project(2.0, 1.0)
        assertEquals(90.0, origin.bearingTo(moved), .01)
        assertEquals(2.0, origin.distanceTo(moved), .01)
        assertNull(LandmarkAlignment.withHeading(origin, 0.0, 0.0, 0.0, 0.0, 0.0))
    }

    @Test fun routeTargetProjectsBackIntoTheAnchoredCameraFrame() {
        val alignment = LandmarkAlignment.withHeading(origin, 3.5, -8.0, 0.4, -0.8, 57.0)!!
        val (x, z) = alignment.local(alignment.project(-1.25, 6.75))
        assertEquals(-1.25f, x, .001f)
        assertEquals(6.75f, z, .001f)
    }

    @Test fun rejectsStationaryCalibrationAndMismatchedLandmarks() {
        assertNull(LandmarkAlignment.from(origin, origin, 0.0, 0.0, 0.0, 0.0))
        assertNull(LandmarkAlignment.from(origin, north, 0.0, 0.0, 1.0, 0.0))
        assertNull(LandmarkAlignment.from(origin, north, 0.0, 0.0, Double.NaN, 0.0))
    }
}
