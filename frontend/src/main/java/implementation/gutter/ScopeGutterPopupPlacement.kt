// Copyright 2000-2026 Magnus Wållberg and contributors. Use of this source code is governed by the GNU GPL v3.0 license.
package implementation.gutter

import java.awt.Dimension
import java.awt.Point
import java.awt.Rectangle

/**
 * Where the gutter popup goes, in screen coordinates. It stays inside [area], the visible part of the
 * editor, so a change that runs past the editor's edge does not push it out of the window.
 *
 * @param rangeTop top of the first line of the change
 * @param rangeBottom bottom of the change, where the popup prefers to start
 * @param clickTop top of the line that was clicked
 * @param clickBottom bottom of that line
 */
internal data class ScopeGutterPopupAnchor(
    val x: Int,
    val rangeTop: Int,
    val rangeBottom: Int,
    val clickTop: Int,
    val clickBottom: Int,
)

internal object ScopeGutterPopupPlacement {

    /** The popup is at most this part of the area high; the diff in it scrolls beyond that. */
    const val MAX_HEIGHT_FRACTION = 0.5

    /** The largest size the popup can have in [area]. */
    fun maxSize(area: Rectangle): Dimension =
        Dimension(area.width, maxOf(1, (area.height * MAX_HEIGHT_FRACTION).toInt()))

    /**
     * The bounds for a popup of [preferred] size, at most [maxSize]: below the change when its end is
     * visible and there is room, below the clicked line when its end is not, else above the change or
     * the clicked line. Always inside [area].
     */
    fun place(area: Rectangle, preferred: Dimension, anchor: ScopeGutterPopupAnchor): Rectangle {
        val max = maxSize(area)
        val width = minOf(preferred.width, max.width)
        val height = minOf(preferred.height, max.height)
        val bottom = area.y + area.height

        /* Each candidate is the popup's top. Below the change keeps it in view; above the change too.
         * Below the clicked line covers the rest of a change that runs past the area anyway. */
        val below = { y: Int -> y.takeIf { y >= area.y && y + height <= bottom } }
        val above = { y: Int -> (y - height).takeIf { y <= bottom && y - height >= area.y } }
        val endVisible = anchor.rangeBottom in area.y..bottom
        val candidates = if (endVisible) {
            listOf(below(anchor.rangeBottom), above(anchor.rangeTop), above(anchor.clickTop), below(anchor.clickBottom))
        } else {
            listOf(below(anchor.clickBottom), above(anchor.rangeTop), above(anchor.clickTop))
        }
        val y = candidates.firstNotNullOfOrNull { it } ?: anchor.clickBottom
        return Rectangle(
            anchor.x.coerceIn(area.x, maxOf(area.x, area.x + area.width - width)),
            y.coerceIn(area.y, maxOf(area.y, bottom - height)),
            width,
            height,
        )
    }

    /**
     * The bounds for a popup of [preferred] size that stays at [location], so that its buttons stay under
     * the mouse while stepping through changes. It is cut at the right and bottom of [area], and moves up
     * only when less than [minHeight] would be left.
     */
    fun placeAt(area: Rectangle, preferred: Dimension, location: Point, minHeight: Int): Rectangle {
        val max = maxSize(area)
        val bottom = area.y + area.height
        val width = minOf(preferred.width, max.width, maxOf(1, area.x + area.width - location.x))
        val height = minOf(preferred.height, max.height)
        val kept = minOf(height, minHeight)
        if (bottom - location.y >= kept) return Rectangle(location.x, location.y, width, minOf(height, bottom - location.y))
        return Rectangle(location.x, maxOf(area.y, bottom - kept), width, kept)
    }

    /**
     * The scroll offset that shows a change beside the popup instead of under it. All values are vertical:
     * [changeTop] and [changeBottom] in the editor's content, [popupTop] and [popupBottom] in the view, which
     * is [viewHeight] high and scrolled to [scrollTop]. The change stays where it is when it is already
     * beside the popup; else it goes in the middle of the larger free part, or at its top if it does not fit.
     */
    fun scrollBeside(
        scrollTop: Int, viewHeight: Int, popupTop: Int, popupBottom: Int,
        changeTop: Int, changeBottom: Int, margin: Int,
    ): Int {
        val top = changeTop - scrollTop
        val bottom = changeBottom - scrollTop
        if (top >= 0 && bottom <= popupTop || top >= popupBottom && bottom <= viewHeight) return scrollTop

        val height = changeBottom - changeTop
        val above = popupTop
        val below = viewHeight - popupBottom
        val fitsAbove = height + 2 * margin <= above
        val fitsBelow = height + 2 * margin <= below
        val useAbove = if (fitsAbove != fitsBelow) fitsAbove else above >= below
        return when {
            useAbove && fitsAbove -> changeTop - (above - height) / 2
            useAbove -> changeTop - margin
            fitsBelow -> changeTop - popupBottom - (below - height) / 2
            else -> changeTop - popupBottom - margin
        }
    }
}
