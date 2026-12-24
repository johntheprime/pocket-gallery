package com.pocketgallery

import com.pocketgallery.ui.gallery.SelectionGesture
import com.pocketgallery.ui.gallery.SelectionSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionGestureTest {

    private val cells = listOf(
        SelectionSwipe.Cell(2, 10L, top = 0, left = 0, bottom = 100, right = 100),
        SelectionSwipe.Cell(3, 11L, top = 0, left = 100, bottom = 100, right = 200),
        SelectionSwipe.Cell(4, 12L, top = 100, left = 0, bottom = 200, right = 100),
        SelectionSwipe.Cell(5, 13L, top = 100, left = 100, bottom = 200, right = 200),
    )

    @Test
    fun `short tap within slop returns the down cell as a tap`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells)
        assertEquals(SelectionGesture.State.PRESSED, g.state)
        assertEquals(
            SelectionGesture.MoveResult.None,
            g.onMove(54f, 55f, cells),
        )
        val tap = g.onUp(54f, 55f)
        assertEquals(10L, tap?.photoId)
        assertEquals(SelectionGesture.State.IDLE, g.state)
    }

    @Test
    fun `moving past slop becomes scroll and can never select or tap even after a pause`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells)
        assertEquals(
            SelectionGesture.MoveResult.Scroll,
            g.onMove(50f, 80f, cells),
        )
        assertEquals(SelectionGesture.State.SCROLLING, g.state)
        // A stationary pointer after scrolling never arms selection.
        assertNull(g.onLongPress(emptySet()))
        assertNull(g.onUp(50f, 80f))
        assertEquals(SelectionGesture.State.IDLE, g.state)
    }

    @Test
    fun `stationary long press selects the down cell and release is never a tap`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 96f, cells)
        // Small settling drift still selects the originally pressed cell.
        assertEquals(
            SelectionGesture.MoveResult.None,
            g.onMove(50f, 104f, cells),
        )
        val paint = g.onLongPress(emptySet())
        assertEquals(listOf(10L), paint?.ids)
        assertEquals(true, paint?.add)
        assertEquals(SelectionGesture.State.PAINTING, g.state)
        assertNull(g.onUp(50f, 104f))
        assertEquals(SelectionGesture.State.IDLE, g.state)
    }

    @Test
    fun `long press on a selected cell starts deselection paint`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(150f, 50f, cells)
        val paint = g.onLongPress(setOf(11L, 12L))
        assertEquals(listOf(11L), paint?.ids)
        assertEquals(false, paint?.add)
    }

    @Test
    fun `dragging while painting returns the span of ids`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells)
        g.onLongPress(emptySet())
        val span = g.onDrag(cells, 150f, 150f)
        assertEquals(listOf(10L, 11L, 12L, 13L), span?.ids)
        assertTrue(span?.add == true)
    }

    @Test
    fun `a fresh tap immediately after a paint gesture works`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells)
        g.onLongPress(emptySet())
        assertNull(g.onUp(50f, 50f)) // release of the paint gesture
        g.onDown(150f, 50f, cells)
        val tap = g.onUp(150f, 50f)
        assertEquals(11L, tap?.photoId)
    }

    @Test
    fun `tap on header is not a photo tap and long press there does nothing`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(500f, 500f, cells)
        assertNull(g.onLongPress(emptySet()))
        g.onDown(500f, 500f, cells)
        val tap = g.onUp(500f, 500f)
        assertNotNull(tap)
        assertNull(tap?.photoId)
    }

    @Test
    fun `group toggle selects a month then clears it when all are selected`() {
        val group = listOf(10L, 11L, 12L)
        val first = SelectionSwipe.toggledGroup(setOf(10L), group)
        assertEquals(setOf(10L, 11L, 12L), first)
        val cleared = SelectionSwipe.toggledGroup(setOf(10L, 11L, 12L, 99L), group)
        assertEquals(setOf(99L), cleared)
        assertEquals(emptySet<Long>(), SelectionSwipe.toggledGroup(emptySet(), emptyList()))
    }

    @Test
    fun `cancel resets any state`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells)
        g.onLongPress(emptySet())
        g.onCancel()
        assertEquals(SelectionGesture.State.IDLE, g.state)
        assertNull(g.onLongPress(emptySet()))
    }

    @Test
    fun `selection mode tap picks the touched cell without painting on down`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells, selectMode = true, selection = emptySet())
        assertEquals(SelectionGesture.State.PRESSED, g.state)
        val tap = g.onUp(54f, 55f)
        assertEquals(10L, tap?.photoId)
        assertEquals(SelectionGesture.State.IDLE, g.state)
    }

    @Test
    fun `horizontal drag in selection mode paints from the touched cell`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells, selectMode = true, selection = emptySet())
        assertEquals(
            SelectionGesture.MoveResult.None,
            g.onMove(58f, 50f, cells, emptySet()),
        )
        val start = g.onMove(150f, 54f, cells, emptySet())
        assertTrue(start is SelectionGesture.MoveResult.StartPaint)
        start as SelectionGesture.MoveResult.StartPaint
        assertEquals(listOf(10L, 11L), start.ids)
        assertTrue(start.add)
        assertEquals(SelectionGesture.State.PAINTING, g.state)
        val span = g.onDrag(cells, 150f, 150f)
        assertEquals(listOf(11L, 12L, 13L), span?.ids)
        assertTrue(span?.add == true)
        assertNull(g.onUp(150f, 150f))
    }

    @Test
    fun `vertical drag in selection mode scrolls and never paints`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells, selectMode = true, selection = setOf(10L))
        assertEquals(
            SelectionGesture.MoveResult.Scroll,
            g.onMove(53f, 150f, cells, setOf(10L)),
        )
        assertEquals(SelectionGesture.State.SCROLLING, g.state)
        assertNull(g.onDrag(cells, 53f, 170f))
        assertNull(g.onUp(53f, 170f))
    }

    @Test
    fun `diagonal selection-mode gestures follow their dominant axis`() {
        val horizontal = SelectionGesture(touchSlopPx = 12f)
        horizontal.onDown(50f, 50f, cells, selectMode = true)
        assertTrue(
            horizontal.onMove(110f, 70f, cells) is SelectionGesture.MoveResult.StartPaint,
        )
        val vertical = SelectionGesture(touchSlopPx = 12f)
        vertical.onDown(50f, 50f, cells, selectMode = true)
        assertEquals(
            SelectionGesture.MoveResult.Scroll,
            vertical.onMove(80f, 120f, cells),
        )
    }

    @Test
    fun `selection mode drag starting on a selected cell deselects the span`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(150f, 50f, cells, selectMode = true, selection = setOf(10L, 11L))
        val start = g.onMove(50f, 50f, cells, setOf(10L, 11L))
        start as SelectionGesture.MoveResult.StartPaint
        assertEquals(listOf(10L, 11L), start.ids)
        assertEquals(false, start.add)
        val span = g.onDrag(cells, 50f, 150f)
        assertEquals(listOf(10L, 11L, 12L), span?.ids)
        assertEquals(false, span?.add)
    }

    @Test
    fun `selection mode long press never paints or blocks scrolling`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells, selectMode = true, selection = setOf(10L))
        assertNull(g.onLongPress(setOf(10L)))
        assertEquals(SelectionGesture.State.PRESSED, g.state)
        assertEquals(
            SelectionGesture.MoveResult.Scroll,
            g.onMove(52f, 140f, cells, setOf(10L)),
        )
    }

    @Test
    fun `long press can be disabled without breaking taps or scrolling`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells, longPressEnabled = false)
        assertFalse(g.canLongPress())
        assertNull(g.onLongPress(emptySet()))
        assertEquals(SelectionGesture.State.PRESSED, g.state)
        assertEquals(10L, g.onUp(50f, 50f)?.photoId)
        val g2 = SelectionGesture(touchSlopPx = 12f)
        g2.onDown(50f, 50f, cells, longPressEnabled = false)
        assertEquals(SelectionGesture.MoveResult.Scroll, g2.onMove(50f, 90f, cells))
    }

    @Test
    fun `pause right after a scroll suppresses long press selection`() {
        assertTrue(SelectionGesture.suppressLongPressAfterScroll(5_000L, 4_800L))
        assertFalse(SelectionGesture.suppressLongPressAfterScroll(5_500L, 4_800L))
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(
            50f, 50f, cells,
            suppressLongPress = SelectionGesture.suppressLongPressAfterScroll(5_000L, 4_800L),
        )
        assertFalse(g.canLongPress())
        assertNull(g.onLongPress(emptySet()))
        assertEquals(10L, g.onUp(50f, 50f)?.photoId)
    }

    @Test
    fun `selection mode down on a header keeps tap and scroll available`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(500f, 500f, cells, selectMode = true, selection = setOf(10L))
        assertEquals(SelectionGesture.State.PRESSED, g.state)
        assertEquals(
            SelectionGesture.MoveResult.Scroll,
            g.onMove(500f, 530f, cells, setOf(10L)),
        )
        assertEquals(SelectionGesture.State.SCROLLING, g.state)
        val g2 = SelectionGesture(touchSlopPx = 12f)
        g2.onDown(500f, 500f, cells, selectMode = true, selection = setOf(10L))
        val tap = g2.onUp(500f, 500f)
        assertNotNull(tap)
        assertNull(tap?.photoId)
    }
}
