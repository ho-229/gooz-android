package app.gooz.android

import app.gooz.android.map.routing.AislePoint
import app.gooz.android.map.routing.IndoorWalkableArea
import org.junit.Assert.*
import org.junit.Test

class IndoorWalkableAreaTest {
    private fun p(x: Int, y: Int) = AislePoint(x.toDouble(), y.toDouble())
    private fun rectangle(left: Int, bottom: Int, right: Int, top: Int) =
        listOf(p(left, bottom), p(right, bottom), p(right, top), p(left, top))

    @Test fun staircaseInOpenAisleBecomesOneStraightSegment() {
        val area = IndoorWalkableArea(rectangle(0, 0, 20, 20), emptyList())
        val staircase = listOf(p(1, 1), p(1, 2), p(2, 2), p(2, 3), p(3, 3), p(3, 4), p(4, 4))
        assertEquals(listOf(staircase.first(), staircase.last()), area.straighten(staircase))
    }

    @Test fun shortcutCannotCutThroughATableOrClipItsClearance() {
        val area = IndoorWalkableArea(rectangle(0, 0, 20, 20), listOf(rectangle(6, 6, 10, 10)))
        assertFalse(area.canWalk(p(2, 8), p(14, 8)))
        assertFalse(area.canWalk(AislePoint(2.0, 5.8), AislePoint(14.0, 5.8)))
        assertFalse(area.canWalk(AislePoint(5.8, 6.0), AislePoint(6.0, 5.8)))
        assertTrue(area.canWalk(p(2, 5), p(14, 5)))
        val path = area.straighten(listOf(p(2, 8), p(2, 5), p(11, 5), p(14, 5), p(14, 8)))
        assertTrue(path.size > 2)
        assertEquals(p(2, 8), path.first()); assertEquals(p(14, 8), path.last())
        assertTrue(path.zipWithNext().all { (a, b) -> area.canWalk(a, b) })
    }

    @Test fun shortcutCannotLeaveAConcaveHallEvenWhenBothEndsAreInside() {
        val area = IndoorWalkableArea(listOf(p(0, 0), p(12, 0), p(12, 4), p(4, 4), p(4, 12), p(0, 12)), emptyList())
        assertFalse(area.canWalk(p(2, 10), p(10, 2)))
        assertEquals(listOf(p(2, 10), p(2, 2), p(10, 2)), area.straighten(listOf(p(2, 10), p(2, 2), p(10, 2))))
    }
}
