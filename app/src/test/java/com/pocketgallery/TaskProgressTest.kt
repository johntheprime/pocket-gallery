package com.pocketgallery

import com.pocketgallery.ui.gallery.TaskEtaState
import com.pocketgallery.ui.gallery.estimateRemainingMs
import com.pocketgallery.ui.gallery.formatEta
import com.pocketgallery.ui.gallery.recordTaskEta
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
    fun `remaining estimate waits for two recent completions`() {
        var state: TaskEtaState = recordTaskEta(null, done = 0, total = 100, nowMs = 0L)
        assertNull(estimateRemainingMs(state, done = 0, remaining = 100))

        state = recordTaskEta(state, done = 1, total = 100, nowMs = 5_000L)
        assertNull(estimateRemainingMs(state, done = 1, remaining = 99))

        state = recordTaskEta(state, done = 2, total = 100, nowMs = 10_000L)
        assertEquals(490_000L, estimateRemainingMs(state, done = 2, remaining = 98))
    }

    @Test
    fun `remaining estimate ignores a slow first photo once window rolls`() {
        var state: TaskEtaState? = recordTaskEta(null, done = 0, total = 100, nowMs = 0L)
        state = recordTaskEta(state, done = 1, total = 100, nowMs = 20_000L)
        var now = 20_000L
        for (done in 2..11) {
            now += 100L
            state = recordTaskEta(state, done = done, total = 100, nowMs = now)
        }
        // The slow first photo has dropped out: last 10 photos took 1s total.
        assertEquals(8_900L, estimateRemainingMs(state!!, done = 11, remaining = 89))
    }

    @Test
    fun `remaining estimate resets when task changes or restarts`() {
        var state = recordTaskEta(null, done = 0, total = 100, nowMs = 0L)
        state = recordTaskEta(state, done = 2, total = 100, nowMs = 4_000L)

        val newTotal = recordTaskEta(state, done = 2, total = 200, nowMs = 5_000L)
        assertNull(estimateRemainingMs(newTotal, done = 2, remaining = 198))

        val restarted = recordTaskEta(state, done = 1, total = 100, nowMs = 6_000L)
        assertNull(estimateRemainingMs(restarted, done = 1, remaining = 99))
    }

    @Test
    fun `remaining estimate returns null when finished or elapsed is zero`() {
        val instant = recordTaskEta(null, done = 0, total = 10, nowMs = 1_000L)
        val jumped = recordTaskEta(instant, done = 2, total = 10, nowMs = 1_000L)
        assertNull(estimateRemainingMs(jumped, done = 2, remaining = 8))
        assertNull(estimateRemainingMs(jumped, done = 2, remaining = 0))
    }

    @Test
    fun `formats eta minutes and hours`() {
        assertEquals("1m", formatEta(1_000L))
        assertEquals("2m", formatEta(120_000L))
        assertEquals("1h 5m", formatEta(65 * 60_000L))
    }
}
