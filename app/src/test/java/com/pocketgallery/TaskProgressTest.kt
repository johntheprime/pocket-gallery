package com.pocketgallery

import com.pocketgallery.ui.gallery.estimateRemainingMs
import com.pocketgallery.ui.gallery.formatEta
import com.pocketgallery.ui.gallery.taskProgressPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun `remaining estimate waits for a stable sample`() {
        assertNull(estimateRemainingMs(done = 0, remaining = 10, elapsedMs = 10_000L))
        assertNull(estimateRemainingMs(done = 1, remaining = 10, elapsedMs = 10_000L))
        assertNull(estimateRemainingMs(done = 2, remaining = 10, elapsedMs = 4_999L))
        assertNull(estimateRemainingMs(done = 2, remaining = 0, elapsedMs = 10_000L))
    }

    @Test
    fun `remaining estimate scales elapsed time by progress`() {
        // 5 photos took 25s; 15 photos remain → 75s.
        assertEquals(75_000L, estimateRemainingMs(done = 5, remaining = 15, elapsedMs = 25_000L))
        assertEquals(10_000L, estimateRemainingMs(done = 2, remaining = 4, elapsedMs = 5_000L))
    }

    @Test
    fun `formats eta minutes and hours`() {
        assertEquals("1m", formatEta(1_000L))
        assertEquals("2m", formatEta(120_000L))
        assertEquals("1h 5m", formatEta(65 * 60_000L))
    }
}
