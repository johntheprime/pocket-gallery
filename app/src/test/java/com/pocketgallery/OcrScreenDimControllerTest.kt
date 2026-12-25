package com.pocketgallery

import com.pocketgallery.ocr.OcrScreenDimController
import com.pocketgallery.ocr.OcrScreenKeeper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrScreenDimControllerTest {

    private class Clock(var now: Long = 1_000_000L) {
        fun advance(ms: Long) { now += ms }
        fun get(): Long = now
    }

    @Test
    fun `dims after five minutes of inactivity without releasing keep-screen-on`() {
        val clock = Clock()
        val c = OcrScreenDimController(nowMs = clock::get)

        assertEquals(OcrScreenKeeper.DIM_AFTER_MS, c.setActive(true))
        assertTrue(c.keepScreenOn)
        assertFalse(c.isDimmed)

        clock.advance(OcrScreenKeeper.DIM_AFTER_MS - 1)
        assertFalse(c.onDimTimer())
        assertFalse(c.isDimmed)
        assertTrue(c.keepScreenOn)

        clock.advance(1)
        assertTrue(c.onDimTimer())
        assertTrue(c.isDimmed)
        assertTrue(c.keepScreenOn) // still pinned awake while dimmed
    }

    @Test
    fun `touch after dimming immediately un-dims and restarts full countdown`() {
        val clock = Clock()
        val c = OcrScreenDimController(nowMs = clock::get)
        c.setActive(true)

        clock.advance(OcrScreenKeeper.DIM_AFTER_MS + 30_000)
        assertTrue(c.onDimTimer())
        assertTrue(c.isDimmed)

        clock.advance(10_000)
        val delay = c.onUserInteraction()
        assertEquals(OcrScreenKeeper.DIM_AFTER_MS, delay)
        assertFalse(c.isDimmed)
        assertTrue(c.keepScreenOn)

        // Four minutes later it must still be bright.
        clock.advance(4 * 60_000L)
        assertFalse(c.onDimTimer())
        assertFalse(c.isDimmed)

        // A further minute (five since touch) dims again.
        clock.advance(60_000L)
        assertTrue(c.onDimTimer())
        assertTrue(c.isDimmed)
    }

    @Test
    fun `continuous interaction prevents dimming indefinitely`() {
        val clock = Clock()
        val c = OcrScreenDimController(nowMs = clock::get)
        c.setActive(true)

        repeat(20) {
            clock.advance(60_000L) // touch every minute, for 20 minutes
            assertEquals(OcrScreenKeeper.DIM_AFTER_MS, c.onUserInteraction())
        }
        assertFalse(c.isDimmed)
        assertFalse(c.onDimTimer())
        assertTrue(c.keepScreenOn)
    }

    @Test
    fun `stale timer fired early does not dim and reports remaining delay`() {
        val clock = Clock()
        val c = OcrScreenDimController(nowMs = clock::get)
        c.setActive(true)

        clock.advance(100_000L)
        c.onUserInteraction() // touch 100s in
        clock.advance(150_000L) // 150s after touch; old timer might fire here

        assertFalse(c.onDimTimer())
        assertFalse(c.isDimmed)
        assertEquals(150_000L, c.remainingBeforeDimMs())
    }

    @Test
    fun `pausing or finishing OCR cancels dimming and clears keep-screen-on`() {
        val clock = Clock()
        val c = OcrScreenDimController(nowMs = clock::get)
        c.setActive(true)
        clock.advance(OcrScreenKeeper.DIM_AFTER_MS)
        assertTrue(c.onDimTimer())
        assertTrue(c.isDimmed)

        assertNull(c.setActive(false))
        assertFalse(c.isDimmed)
        assertFalse(c.keepScreenOn)
        assertFalse(c.onDimTimer())
        assertNull(c.onUserInteraction())
    }

    @Test
    fun `returning to foreground while OCR active starts bright with fresh timer`() {
        val clock = Clock()
        val c = OcrScreenDimController(nowMs = clock::get)
        c.setActive(true)
        clock.advance(OcrScreenKeeper.DIM_AFTER_MS)
        assertTrue(c.onDimTimer())

        // Activity paused then resumed while OCR is still active.
        c.setActive(false)
        assertEquals(OcrScreenKeeper.DIM_AFTER_MS, c.setActive(true))
        assertFalse(c.isDimmed)
        assertTrue(c.keepScreenOn)
    }

    @Test
    fun `screen keeper ref-counts overlapping OCR jobs`() {
        OcrScreenKeeper.reset()
        val a = OcrScreenKeeper.acquire()
        val b = OcrScreenKeeper.acquire()
        assertTrue(OcrScreenKeeper.active.value)
        a.close()
        assertTrue(OcrScreenKeeper.active.value)
        b.close()
        assertFalse(OcrScreenKeeper.active.value)
        OcrScreenKeeper.release() // extra release is a safe no-op
        assertFalse(OcrScreenKeeper.active.value)
    }
}
