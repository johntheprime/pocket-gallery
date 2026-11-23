package com.pocketgallery

import com.pocketgallery.ui.gallery.shouldJumpToLatest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Back from a viewer/search must not retrigger a previously handled jump. */
class JumpToLatestTest {

    @Test
    fun `a new tick fires the jump`() {
        assertTrue(shouldJumpToLatest(tick = 1, handledTick = 0))
    }

    @Test
    fun `re-entering the gallery does not reuse the handled tick`() {
        assertFalse(shouldJumpToLatest(tick = 1, handledTick = 1))
    }

    @Test
    fun `the initial tick does nothing`() {
        assertFalse(shouldJumpToLatest(tick = 0, handledTick = 0))
    }

    @Test
    fun `a later double tap fires again`() {
        assertTrue(shouldJumpToLatest(tick = 2, handledTick = 1))
    }
}
