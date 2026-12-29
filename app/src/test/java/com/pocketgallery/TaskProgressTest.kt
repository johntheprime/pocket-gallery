package com.pocketgallery

import com.pocketgallery.ui.gallery.ETA_REFRESH_MS
import com.pocketgallery.ui.gallery.RECENT_ETA_WINDOW
import com.pocketgallery.ui.gallery.TaskEtaState
import com.pocketgallery.ui.gallery.TaskEtaTracker
import com.pocketgallery.ui.gallery.estimateRemainingMs
import com.pocketgallery.ui.gallery.formatEta
import com.pocketgallery.ui.gallery.recordTaskEta
import com.pocketgallery.ui.gallery.taskProgressPercent
import com.pocketgallery.ui.gallery.updateTaskEtaTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `fast scan averages rate over seconds instead of ten completions`() {
        val total = 10_000
        var state: TaskEtaState? = recordTaskEta(null, done = 0, total = total, nowMs = 0L)
        // 50 photos/s for 4 s, with one progress update every 20 ms.
        for (step in 1..200) {
            state = recordTaskEta(state, done = step, total = total, nowMs = step * 20L)
        }
        val current = state!!
        assertTrue(current.samples.size > RECENT_ETA_WINDOW)
        assertTrue(current.samples.last().atMs - current.samples.first().atMs >= 3_900L)
        // 20 ms/photo * 9800 remaining = 196 s.
        assertEquals(196_000L, estimateRemainingMs(current, done = 200, remaining = 9_800))
    }

    @Test
    fun `estimate waits for a minimum window span`() {
        var state: TaskEtaState? = recordTaskEta(null, done = 0, total = 100, nowMs = 0L)
        state = recordTaskEta(state, done = 1, total = 100, nowMs = 100L)
        state = recordTaskEta(state, done = 2, total = 100, nowMs = 200L)
        assertNull(estimateRemainingMs(state, done = 2, remaining = 98))
        state = recordTaskEta(state, done = 3, total = 100, nowMs = 600L)
        assertNotNull(estimateRemainingMs(state, done = 3, remaining = 97))
    }

    @Test
    fun `visible eta changes at most once per refresh interval`() {
        val total = 10_000
        var tracker = TaskEtaTracker()
        // Warm up to a steady 50 photos/s (20 ms/photo -> "3m" remaining).
        for (step in 0..200) {
            tracker = updateTaskEtaTracker(tracker, done = step, total = total, nowMs = step * 20L)
        }
        assertEquals("3m", formatEta(tracker.shownMs!!))
        val firstShownAt = tracker.shownAtMs

        // Rate doubles to 100 photos/s; the raw estimate drops below "3m",
        // but the visible value must hold until the refresh interval passes.
        var now = 4_020L
        var done = 201
        while (now + 20L < firstShownAt + ETA_REFRESH_MS) {
            now += 20L
            done += 2
            tracker = updateTaskEtaTracker(tracker, done = done, total = total, nowMs = now)
        }
        assertEquals("3m", formatEta(tracker.shownMs!!))

        now = firstShownAt + ETA_REFRESH_MS
        done += 50
        tracker = updateTaskEtaTracker(tracker, done = done, total = total, nowMs = now)
        assertNotEquals("3m", formatEta(tracker.shownMs!!))
    }

    @Test
    fun `formats eta minutes and hours`() {
        assertEquals("1m", formatEta(1_000L))
        assertEquals("2m", formatEta(120_000L))
        assertEquals("1h 5m", formatEta(65 * 60_000L))
    }
}
