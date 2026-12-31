package com.pocketgallery

import com.pocketgallery.ui.detail.CompareCutout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompareCutoutTest {

    private fun argb(a: Int, r: Int, g: Int, b: Int) =
        (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun whiteSquareOnBlack(): Pair<IntArray, Pair<Int, Int>> {
        // 4x4 black frame around a 2x2 white center.
        val px = IntArray(16) { argb(255, 0, 0, 0) }
        px[5] = argb(255, 255, 255, 255)
        px[6] = argb(255, 255, 255, 255)
        px[9] = argb(255, 255, 255, 255)
        px[10] = argb(255, 255, 255, 255)
        return px to (4 to 4)
    }

    @Test
    fun `white background keys out and dark subject stays opaque`() {
        val (px, size) = whiteSquareOnBlack().let { it.first to it.second }
        // Invert to a white background with a black subject.
        repeat(px.size) { i -> px[i] = px[i] xor 0x00FFFFFF }
        val (w, h) = size
        CompareCutout.apply(px, w, h, tolerance = 0.12f)
        // Border (white) is fully transparent.
        assertEquals(0, px[0] ushr 24 and 0xFF)
        assertEquals(0, px[15] ushr 24 and 0xFF)
        // Subject (black) stays fully opaque with its RGB channels untouched.
        assertEquals(255, px[5] ushr 24 and 0xFF)
        assertEquals(0, px[5] ushr 16 and 0xFF)
        assertEquals(0, px[5] ushr 8 and 0xFF)
        assertEquals(0, px[5] and 0xFF)
    }

    @Test
    fun `black background keys out and bright subject stays opaque`() {
        val (px, size) = whiteSquareOnBlack()
        val (w, h) = size
        CompareCutout.apply(px, w, h, tolerance = 0.12f)
        assertEquals(0, px[0] ushr 24 and 0xFF)
        assertEquals(255, px[5] ushr 24 and 0xFF)
    }

    @Test
    fun `colored background keys its own tone and keeps contrasting subject`() {
        // Pure red background, white subject.
        val px = IntArray(9) { argb(255, 255, 0, 0) }
        px[4] = argb(255, 255, 255, 255)
        CompareCutout.apply(px, 3, 3, tolerance = 0.12f)
        assertEquals(0, px[0] ushr 24 and 0xFF)
        assertEquals(255, px[4] ushr 24 and 0xFF)
    }

    @Test
    fun `alpha ramps smoothly just above the tolerance`() {
        val bg = floatArrayOf(1f, 1f, 1f)
        // Blue dropped by 0.208 -> normalized RGB distance 0.12; with
        // tolerance 0.10 and soft edge 0.10 -> (0.12-0.10)/0.10 = 20% alpha.
        assertEquals(51, CompareCutout.alphaFor(1f, 1f, 0.792f, bg[0], bg[1], bg[2], 0.10f))
        // Deep inside the tolerance band: fully transparent.
        assertEquals(0, CompareCutout.alphaFor(1f, 1f, 1f, bg[0], bg[1], bg[2], 0.10f))
        // Far away: fully opaque.
        assertEquals(255, CompareCutout.alphaFor(0f, 0f, 0f, bg[0], bg[1], bg[2], 0.10f))
    }

    @Test
    fun `larger tolerance removes more of the near-background rim`() {
        val (px, size) = whiteSquareOnBlack()
        val (w, h) = size
        // A near-background gray rim pixel: dark gray close to black.
        px[1] = argb(255, 40, 40, 40)
        CompareCutout.apply(px, w, h, tolerance = 0.05f)
        assertTrue("gray rim should survive a tight tolerance", (px[1] ushr 24 and 0xFF) > 100)
        CompareCutout.apply(px, w, h, tolerance = 0.35f)
        assertTrue("gray rim should key out with a wide tolerance", (px[1] ushr 24 and 0xFF) < 100)
    }

    @Test
    fun `border average color detects the rim tone`() {
        val px = IntArray(16) { argb(255, 255, 255, 255) }
        val bg = CompareCutout.borderAverageColor(px, 4, 4)
        assertEquals(1f, bg[0], 1e-4f)
        assertEquals(1f, bg[1], 1e-4f)
        assertEquals(1f, bg[2], 1e-4f)
    }
}
