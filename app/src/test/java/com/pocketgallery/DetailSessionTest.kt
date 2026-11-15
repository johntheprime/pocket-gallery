package com.pocketgallery

import com.pocketgallery.ui.detail.DetailSession
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailSessionTest {

    @Test
    fun `start target survives current-page updates`() {
        val session = DetailSession(listOf(10L, 20L, 30L, 40L), startIndex = 3)

        // The pager emits currentPage = 0 before the initial jump.
        session.select(0)

        assertEquals(3, session.startIndex)
        assertEquals(0, session.currentIndex)
    }

    @Test
    fun `start target is clamped to the id list`() {
        assertEquals(2, DetailSession(listOf(1L, 2L, 3L), 99).startIndex)
        assertEquals(0, DetailSession(listOf(1L, 2L, 3L), -5).startIndex)
        assertEquals(0, DetailSession(emptyList(), 7).startIndex)
    }
}
