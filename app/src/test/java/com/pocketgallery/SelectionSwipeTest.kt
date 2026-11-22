package com.pocketgallery

import com.pocketgallery.ui.gallery.SelectionSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionSwipeTest {

    private val cells = listOf(
        SelectionSwipe.Cell(2, 10L, top = 0, left = 0, bottom = 100, right = 100),
        SelectionSwipe.Cell(3, 11L, top = 0, left = 100, bottom = 100, right = 200),
        SelectionSwipe.Cell(4, 12L, top = 100, left = 0, bottom = 200, right = 100),
        // 5 = month header (skipped by the UI)
        SelectionSwipe.Cell(6, 13L, top = 200, left = 0, bottom = 300, right = 100),
    )

    @Test
    fun `hit test maps a pointer to the photo cell`() {
        assertEquals(10L, SelectionSwipe.cellAt(cells, 50f, 50f)?.photoId)
        assertEquals(11L, SelectionSwipe.cellAt(cells, 150f, 50f)?.photoId)
        assertEquals(13L, SelectionSwipe.cellAt(cells, 20f, 250f)?.photoId)
    }

    @Test
    fun `hit test ignores headers and outside positions`() {
        assertNull(SelectionSwipe.cellAt(cells, 150f, 150f)) // empty slot
        assertNull(SelectionSwipe.cellAt(cells, 500f, 500f))
    }

    @Test
    fun `long press uses the down position when the finger drifted into the next row`() {
        // The drag detector reports where the finger was when the long-press
        // timer fired (y=104, row 2), not where it touched down (y=96, row 1).
        assertEquals(
            10L,
            SelectionSwipe.startCell(cells, downX = 50f, downY = 96f, dragX = 50f, dragY = 104f)
                ?.photoId,
        )
        // A down over a header/gap has no photo; fall back to the reported spot.
        assertEquals(
            13L,
            SelectionSwipe.startCell(cells, downX = 150f, downY = 150f, dragX = 20f, dragY = 250f)
                ?.photoId,
        )
    }

    @Test
    fun `early drag drift stays on the long-pressed cell`() {
        val start = requireNotNull(SelectionSwipe.startCell(cells, 50f, 96f, 50f, 104f))
        // Small settling drift must not paint the photo in the next row.
        assertEquals(
            10L,
            SelectionSwipe.cellAfterDrift(
                cells,
                start = start,
                downX = 50f,
                downY = 96f,
                x = 50f,
                y = 104f,
                slopPx = 12f,
            ).photoId,
        )
        // A deliberate downward drag does select the next row.
        assertEquals(
            12L,
            SelectionSwipe.cellAfterDrift(
                cells,
                start = start,
                downX = 50f,
                downY = 96f,
                x = 50f,
                y = 130f,
                slopPx = 12f,
            ).photoId,
        )
    }

    @Test
    fun `swipe starting on an unselected photo adds, on a selected one removes`() {
        assertTrue(SelectionSwipe.selectMode(emptySet(), 10L))
        assertTrue(SelectionSwipe.selectMode(setOf(11L), 10L))
        assertFalse(SelectionSwipe.selectMode(setOf(10L), 10L))
    }

    @Test
    fun `span is direction independent`() {
        assertEquals(2..6, SelectionSwipe.span(2, 6))
        assertEquals(2..6, SelectionSwipe.span(6, 2))
    }

    @Test
    fun `fast drags select every photo between the two touched cells`() {
        // Fingers can skip cells between move events; the span fills them in
        // and leaves headers (index 5) alone.
        assertEquals(listOf(10L, 11L, 12L, 13L), SelectionSwipe.idsInSpan(cells, 2, 6))
        assertEquals(listOf(11L, 12L), SelectionSwipe.idsInSpan(cells, 4, 3))
    }
}
