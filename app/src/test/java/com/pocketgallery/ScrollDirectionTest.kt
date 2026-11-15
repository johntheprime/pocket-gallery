package com.pocketgallery

import com.pocketgallery.ui.gallery.ScrollDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollDirectionTest {

    @Test
    fun `larger item index means scrolling down`() {
        assertEquals(ScrollDirection.DOWN, ScrollDirection.of(2, 10, 3, 10))
        assertEquals(ScrollDirection.UP, ScrollDirection.of(3, 10, 2, 10))
    }

    @Test
    fun `offset changes within the same item`() {
        assertEquals(ScrollDirection.DOWN, ScrollDirection.of(5, 100, 5, 160))
        assertEquals(ScrollDirection.UP, ScrollDirection.of(5, 160, 5, 100))
        assertEquals(ScrollDirection.NONE, ScrollDirection.of(5, 100, 5, 105))
    }

    @Test
    fun `threshold is configurable`() {
        assertEquals(ScrollDirection.NONE, ScrollDirection.of(0, 0, 0, 2))
        assertEquals(ScrollDirection.DOWN, ScrollDirection.of(0, 0, 0, 2, threshold = 1))
    }
}
