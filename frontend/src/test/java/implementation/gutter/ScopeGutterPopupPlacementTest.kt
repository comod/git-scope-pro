package implementation.gutter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle

class ScopeGutterPopupPlacementTest {
    /** The visible editor: y from 100 to 700, so the popup is at most 300 high. */
    private val area = Rectangle(0, 100, 800, 600)

    @Test
    fun belowAVisibleChange() {
        assertEquals(Rectangle(10, 300, 400, 200), place(400, 200, change = 200 to 300, click = 220))
    }

    @Test
    fun aboveAChangeWithoutRoomBelowIt() {
        assertEquals(350, place(400, 200, change = 550 to 650, click = 560).y)
    }

    @Test
    fun belowTheClickedLineWhenTheChangeRunsPastTheBottom() {
        assertEquals(340, place(400, 200, change = 300 to 1500, click = 320).y)
    }

    @Test
    fun belowTheClickedLineWhenTheChangeRunsPastBothEdges() {
        assertEquals(420, place(400, 200, change = -500 to 2000, click = 400).y)
    }

    @Test
    fun aboveTheChangeWhenItRunsPastTheBottomFromLowDown() {
        assertEquals(300, place(400, 200, change = 500 to 1500, click = 600).y)
    }

    @Test
    fun tallDiffIsCappedAtHalfTheEditor() {
        val bounds = place(400, 1000, change = 200 to 220, click = 200)
        assertEquals(300, bounds.height)
        assertEquals(220, bounds.y)
    }

    @Test
    fun movesLeftInsteadOfPastTheRightEdge() {
        assertEquals(400, place(400, 200, change = 200 to 300, click = 220, x = 700).x)
    }

    @Test
    fun wideDiffIsCappedAtTheEditorWidth() {
        val bounds = place(2000, 200, change = 200 to 300, click = 220)
        assertEquals(Rectangle(0, 300, 800, 200), bounds)
    }

    @Test
    fun staysInsideATinyEditor() {
        val tiny = Rectangle(0, 100, 300, 40)
        val anchor = ScopeGutterPopupAnchor(10, 90, 160, 110, 130)
        val bounds = ScopeGutterPopupPlacement.place(tiny, Dimension(400, 200), anchor)
        assertTrue(bounds.toString(), tiny.contains(bounds))
    }

    @Test
    fun staysInPlaceForASmallerDiff() {
        assertEquals(Rectangle(10, 300, 200, 100), placeAt(200, 100, Point(10, 300)))
    }

    @Test
    fun staysInPlaceAndIsCutAtTheBottom() {
        assertEquals(Rectangle(10, 500, 400, 200), placeAt(400, 1000, Point(10, 500)))
    }

    @Test
    fun staysInPlaceAndIsCutAtTheRight() {
        assertEquals(Rectangle(700, 300, 100, 200), placeAt(400, 200, Point(700, 300)))
    }

    @Test
    fun movesUpOnlyToKeepTheMinimumHeight() {
        assertEquals(Rectangle(10, 620, 400, 80), placeAt(400, 200, Point(10, 680)))
    }

    @Test
    fun doesNotScrollAChangeThatIsBesideThePopup() {
        assertEquals(1000, scroll(popup = 300 to 500, change = 1100 to 1200))
        assertEquals(1000, scroll(popup = 300 to 500, change = 1500 to 1550))
    }

    @Test
    fun scrollsAChangeUnderThePopupToTheMiddleOfTheLargerFreePart() {
        // 300 free above, 100 below: the 100 high change goes 100 below the view's top.
        assertEquals(1300, scroll(popup = 300 to 500, change = 1400 to 1500))
    }

    @Test
    fun scrollsBelowThePopupWhenOnlyThatHasRoom() {
        // 100 free above, 400 below: the change goes in the middle below the popup.
        assertEquals(1300, scroll(popup = 100 to 200, change = 1600 to 1800))
    }

    @Test
    fun showsTheStartOfAChangeThatDoesNotFit() {
        assertEquals(1980, scroll(popup = 300 to 500, change = 2000 to 3000))
    }

    private fun placeAt(width: Int, height: Int, location: Point): Rectangle =
        ScopeGutterPopupPlacement.placeAt(area, Dimension(width, height), location, minHeight = 80)

    /** The view is 600 high and scrolled to 1000; lines are 20 high. */
    private fun scroll(popup: Pair<Int, Int>, change: Pair<Int, Int>): Int =
        ScopeGutterPopupPlacement.scrollBeside(1000, 600, popup.first, popup.second, change.first, change.second, 20)

    private fun place(width: Int, height: Int, change: Pair<Int, Int>, click: Int, x: Int = 10): Rectangle {
        val anchor = ScopeGutterPopupAnchor(x, change.first, change.second, click, click + 20)
        val bounds = ScopeGutterPopupPlacement.place(area, Dimension(width, height), anchor)
        assertTrue(bounds.toString(), area.contains(bounds))
        return bounds
    }
}
