package com.pocketgallery

import com.pocketgallery.ui.detail.ViewerDismiss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerDismissTest {

    private val threshold = 240f

    @Test
    fun `only a long enough downward pull dismisses`() {
        assertFalse(ViewerDismiss.shouldDismiss(0f, threshold))
        assertFalse(ViewerDismiss.shouldDismiss(threshold - 1f, threshold))
        assertTrue(ViewerDismiss.shouldDismiss(threshold, threshold))
        assertTrue(ViewerDismiss.shouldDismiss(threshold + 80f, threshold))
    }

    @Test
    fun `progress is clamped between zero and one`() {
        assertEquals(0f, ViewerDismiss.progress(-10f, threshold), 0f)
        assertEquals(0.5f, ViewerDismiss.progress(threshold / 2f, threshold), 0f)
        assertEquals(1f, ViewerDismiss.progress(threshold * 3f, threshold), 0f)
        // Defensive: a zero threshold must not divide by zero.
        assertEquals(0f, ViewerDismiss.progress(100f, 0f), 0f)
    }
}
