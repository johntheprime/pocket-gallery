package com.pocketgallery

import com.pocketgallery.ui.detail.ViewerZoom
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewerZoomTest {

    @Test
    fun `double tap zooms in from fit and resets from zoomed`() {
        assertEquals(2.5f, ViewerZoom.nextDoubleTap(1f))
        assertEquals(1f, ViewerZoom.nextDoubleTap(2.5f))
        assertEquals(1f, ViewerZoom.nextDoubleTap(1.5f))
    }

    @Test
    fun `scale is clamped to 1x-5x`() {
        assertEquals(1f, ViewerZoom.clamp(0.2f))
        assertEquals(5f, ViewerZoom.clamp(9f))
        assertEquals(3f, ViewerZoom.clamp(3f))
    }
}
