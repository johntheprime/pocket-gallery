package com.pocketgallery

import com.pocketgallery.ui.gallery.taskProgressPercent
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskProgressTest {

    @Test
    fun `maps done over total to an integer percentage`() {
        assertEquals(0, taskProgressPercent(0, 100))
        assertEquals(42, taskProgressPercent(42, 100))
        assertEquals(100, taskProgressPercent(100, 100))
        assertEquals(50, taskProgressPercent(1, 2))
        assertEquals(33, taskProgressPercent(1, 3))
    }

    @Test
    fun `clamps overshoot and handles missing totals`() {
        assertEquals(100, taskProgressPercent(150, 100))
        assertEquals(0, taskProgressPercent(5, 0))
        assertEquals(0, taskProgressPercent(-1, 0))
        assertEquals(0, taskProgressPercent(0, 0))
    }
}
