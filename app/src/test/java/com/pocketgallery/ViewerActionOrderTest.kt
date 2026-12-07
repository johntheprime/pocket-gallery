package com.pocketgallery

import com.pocketgallery.data.settings.ViewerAction
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerActionOrderTest {

    @Test
    fun `photo info is last by default`() {
        assertEquals(
            listOf(
                ViewerAction.NEIGHBORS,
                ViewerAction.SIMILAR,
                ViewerAction.TEXT,
                ViewerAction.PROCESS,
                ViewerAction.ARCHIVE,
                ViewerAction.INFO,
            ),
            ViewerAction.DEFAULT_ORDER,
        )
    }

    @Test
    fun `saved order drops unknown and duplicate ids and appends missing actions`() {
        assertEquals(
            listOf(
                ViewerAction.INFO,
                ViewerAction.TEXT,
                ViewerAction.PROCESS,
                ViewerAction.NEIGHBORS,
                ViewerAction.SIMILAR,
                ViewerAction.ARCHIVE,
            ),
            ViewerAction.sanitize(listOf("info", "nope", "text", "info", "process")),
        )
        assertEquals(ViewerAction.DEFAULT_ORDER, ViewerAction.sanitize(emptyList()))
    }

    @Test
    fun `move swaps neighbouring slots and stops at the edges`() {
        val moved = ViewerAction.move(ViewerAction.DEFAULT_ORDER, ViewerAction.ARCHIVE, towardEnd = true)
        assertEquals(ViewerAction.ARCHIVE, moved.last())
        assertEquals(ViewerAction.INFO, moved[4])

        assertEquals(moved, ViewerAction.move(moved, ViewerAction.ARCHIVE, towardEnd = true))
        assertEquals(
            ViewerAction.DEFAULT_ORDER,
            ViewerAction.move(moved, ViewerAction.ARCHIVE, towardEnd = false),
        )
        assertEquals(
            ViewerAction.DEFAULT_ORDER,
            ViewerAction.move(ViewerAction.DEFAULT_ORDER, ViewerAction.INFO, towardEnd = true),
        )
        assertEquals(
            ViewerAction.DEFAULT_ORDER,
            ViewerAction.move(ViewerAction.DEFAULT_ORDER, ViewerAction.NEIGHBORS, towardEnd = false),
        )
    }
}
