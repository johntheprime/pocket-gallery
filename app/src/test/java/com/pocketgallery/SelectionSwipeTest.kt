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
