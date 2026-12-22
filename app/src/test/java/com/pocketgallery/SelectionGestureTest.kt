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
        assertFalse(g.onMove(54f, 55f))
        val tap = g.onUp(54f, 55f)
        assertEquals(10L, tap?.photoId)
        assertEquals(SelectionGesture.State.IDLE, g.state)
    }

    @Test
    fun `moving past slop becomes scroll and can never select or tap even after a pause`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells)
        assertTrue(g.onMove(50f, 80f))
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
        assertFalse(g.onMove(50f, 104f))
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
    fun `selection mode down paints the touched cell immediately`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        val paint = g.onDown(50f, 50f, cells, paintImmediately = true, selection = emptySet())
        assertEquals(listOf(10L), paint?.ids)
        assertEquals(true, paint?.add)
        assertEquals(SelectionGesture.State.PAINTING, g.state)
        // Release never becomes a second tap-toggle.
        assertNull(g.onUp(50f, 50f))
    }

    @Test
    fun `selection mode swipe paints across cells without long press`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        g.onDown(50f, 50f, cells, paintImmediately = true, selection = emptySet())
        val span = g.onDrag(cells, 150f, 150f)
        assertEquals(listOf(10L, 11L, 12L, 13L), span?.ids)
        assertTrue(span?.add == true)
        assertNull(g.onUp(150f, 150f))
    }

    @Test
    fun `selection mode down on a selected cell deselects and paints removal`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        val paint = g.onDown(150f, 50f, cells, paintImmediately = true, selection = setOf(10L, 11L))
        assertEquals(listOf(11L), paint?.ids)
        assertEquals(false, paint?.add)
        val span = g.onDrag(cells, 50f, 50f)
        assertEquals(listOf(10L, 11L), span?.ids)
        assertEquals(false, span?.add)
    }

    @Test
    fun `selection mode down on a header keeps tap and scroll available`() {
        val g = SelectionGesture(touchSlopPx = 12f)
        assertNull(g.onDown(500f, 500f, cells, paintImmediately = true, selection = setOf(10L)))
        assertEquals(SelectionGesture.State.PRESSED, g.state)
        // Moving is a scroll, never a paint.
        assertTrue(g.onMove(500f, 530f))
        assertEquals(SelectionGesture.State.SCROLLING, g.state)
        // A stationary release on the header reports a header tap.
        val g2 = SelectionGesture(touchSlopPx = 12f)
        g2.onDown(500f, 500f, cells, paintImmediately = true, selection = setOf(10L))
        val tap = g2.onUp(500f, 500f)
        assertNotNull(tap)
        assertNull(tap?.photoId)
    }
}
