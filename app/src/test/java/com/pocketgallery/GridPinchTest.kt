package com.pocketgallery

import com.pocketgallery.ui.gallery.GridPinch
import org.junit.Assert.assertEquals
import org.junit.Test

class GridPinchTest {

    @Test
    fun `pinch in accumulates into one zoom-out step`() {
        val pinch = GridPinch()
        assertEquals(0, pinch.onZoom(0.9f))
        assertEquals(1, pinch.onZoom(0.9f)) // 0.81 ≤ 0.85
    }

    @Test
    fun `pinch out accumulates into one zoom-in step`() {
        val pinch = GridPinch()
        assertEquals(0, pinch.onZoom(1.1f))
        assertEquals(-1, pinch.onZoom(1.1f)) // 1.21 ≥ 1.20
    }

    @Test
    fun `reset clears accumulated zoom between gestures`() {
        val pinch = GridPinch()
        pinch.onZoom(0.9f)
        pinch.reset()
        assertEquals(0, pinch.onZoom(0.9f))
    }
}
