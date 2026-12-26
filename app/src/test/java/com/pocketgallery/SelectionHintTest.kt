package com.pocketgallery

import com.pocketgallery.ui.gallery.SelectionHint
import com.pocketgallery.ui.gallery.selectionHint
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionHintTest {

    @Test
    fun `empty selection always shows the getting-started hint`() {
        assertEquals(SelectionHint.EMPTY, selectionHint(selectionEmpty = true, dragHintEnabled = true))
        assertEquals(SelectionHint.EMPTY, selectionHint(selectionEmpty = true, dragHintEnabled = false))
    }

    @Test
    fun `selected photos show the drag-direction hint when enabled`() {
        assertEquals(
            SelectionHint.DRAG_DIRECTION,
            selectionHint(selectionEmpty = false, dragHintEnabled = true),
        )
    }

    @Test
    fun `selected photos hide the extra hint when the setting is off`() {
        assertEquals(
            SelectionHint.NONE,
            selectionHint(selectionEmpty = false, dragHintEnabled = false),
        )
    }
}
