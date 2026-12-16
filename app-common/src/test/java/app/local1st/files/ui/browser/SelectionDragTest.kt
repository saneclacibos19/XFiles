package app.local1st.files.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionDragTest {

    private val rows = listOf(
        RowSpan(0, 100f, 156f),
        RowSpan(1, 156f, 212f),
        RowSpan(2, 212f, 268f),
        RowSpan(3, 268f, 324f),
    )

    @Test
    fun aFastMoveCrossesEveryRowInBetween() {
        // From inside row 0 straight into row 3: rows 1 and 2 are crossed, none skipped.
        assertEquals(listOf(0, 1, 2, 3), rowsCrossed(130f, 300f, rows))
        assertEquals(listOf(0, 1, 2, 3), rowsCrossed(300f, 130f, rows))
    }

    @Test
    fun aMoveWithinOneRowHitsOnlyThatRow() {
        assertEquals(listOf(1), rowsCrossed(160f, 200f, rows))
        assertEquals(listOf(1), rowsCrossed(200f, 160f, rows))
    }

    @Test
    fun aStationaryPointerHitsTheHalfOpenRowBandItSitsIn() {
        assertEquals(listOf(0), rowsCrossed(155f, 155f, rows))
        assertEquals(listOf(1), rowsCrossed(156f, 156f, rows))
        assertEquals(listOf(2), rowsCrossed(212f, 212f, rows))
        assertEquals(emptyList<Int>(), rowsCrossed(99f, 99f, rows))
        assertEquals(emptyList<Int>(), rowsCrossed(324f, 324f, rows))
    }

    @Test
    fun aLongMoveReportsRowsInListOrder() {
        assertEquals(listOf(0, 1, 2, 3), rowsCrossed(120f, 320f, rows).sorted())
    }

    @Test
    fun theCircleStripIsAtTheTrailingEdge() {
        // LTR: right edge inside the row's 4 px inset, 48 px wide.
        assertTrue(selectionCircleHitX(950f, 1000f, 4f, 48f, rtl = false))
        assertTrue(selectionCircleHitX(948f, 1000f, 4f, 48f, rtl = false))
        assertFalse(selectionCircleHitX(947f, 1000f, 4f, 48f, rtl = false))
        assertFalse(selectionCircleHitX(996f, 1000f, 4f, 48f, rtl = false))
        // RTL: mirrored to the left edge.
        assertTrue(selectionCircleHitX(20f, 1000f, 4f, 48f, rtl = true))
        assertFalse(selectionCircleHitX(52f, 1000f, 4f, 48f, rtl = true))
        assertFalse(selectionCircleHitX(950f, 1000f, 4f, 48f, rtl = true))
    }

    @Test
    fun edgeSpeedStartsSmallGrowsNearerAndRampsOverTimeAndCaps() {
        val top = 100f
        val bottom = 1100f
        val edge = 100f
        val mid = targetAutoScrollSpeed(600f, top, bottom, edge, 10f, 1000f, 0f)
        assertEquals(0f, mid, 0f)

        val justInTop = targetAutoScrollSpeed(199f, top, bottom, edge, 10f, 1000f, 0f)
        val nearTop = targetAutoScrollSpeed(110f, top, bottom, edge, 10f, 1000f, 0f)
        assertTrue(justInTop < 0f)
        assertTrue(nearTop < justInTop)

        val bottomEdge = targetAutoScrollSpeed(1001f, top, bottom, edge, 10f, 1000f, 0f)
        assertTrue(bottomEdge > 0f)

        val laterTop = targetAutoScrollSpeed(110f, top, bottom, edge, 10f, 1000f, 5f)
        assertTrue(laterTop < nearTop)
        assertTrue(-laterTop <= 1000f)

        val capped = targetAutoScrollSpeed(0f, top, bottom, edge, 10f, 1000f, 100f)
        assertEquals(-1000f, capped, 0f)
    }

    @Test
    fun speedOutsideTheEdgeZoneIsZero() {
        assertEquals(0f, targetAutoScrollSpeed(300f, 100f, 1100f, 100f, 10f, 1000f, 10f), 0f)
        assertEquals(0f, targetAutoScrollSpeed(300f, 100f, 100f, 100f, 10f, 1000f, 10f), 0f)
    }

    @Test
    fun leavingTheEdgeDecaysToAStop() {
        var speed = 500f
        repeat(60) {
            speed = approachAutoScrollSpeed(speed, 0f, 1f / 60f, 0.07f, 1f)
        }
        assertEquals(0f, speed, 0f)
    }

    @Test
    fun speedApproachesTargetButNeverOvershootsIt() {
        var speed = 0f
        repeat(10) {
            speed = approachAutoScrollSpeed(speed, 400f, 1f / 60f, 0.09f, 1f)
            assertTrue(speed in 0f..400f)
        }
        assertTrue(speed > 0f)
    }
}
