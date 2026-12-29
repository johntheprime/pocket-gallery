package com.pocketgallery

import com.pocketgallery.data.embedding.ImagePreprocessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImagePreprocessorTest {

    @Test
    fun `plan scales short side to default target and center crops`() {
        val plan = ImagePreprocessor.plan(srcWidth = 400, srcHeight = 200)
        assertEquals(136, plan.scaledHeight)
        assertEquals(272, plan.scaledWidth)
        assertEquals(68, plan.cropX) // (272-136)/2
        assertEquals(0, plan.cropY)
        assertEquals(136, plan.cropSize)
    }

    @Test
    fun `plan handles portrait at default target`() {
        val plan = ImagePreprocessor.plan(srcWidth = 100, srcHeight = 300)
        assertEquals(136, plan.scaledWidth)
        assertTrue(plan.scaledHeight >= 136)
        assertEquals(0, plan.cropX)
        assertEquals((plan.scaledHeight - 136) / 2, plan.cropY)
        assertEquals(136, plan.cropSize)
    }

    @Test
    fun `plan handles square at default target`() {
        val plan = ImagePreprocessor.plan(srcWidth = 512, srcHeight = 512)
        assertEquals(136, plan.scaledWidth)
        assertEquals(136, plan.scaledHeight)
        assertEquals(0, plan.cropX)
        assertEquals(0, plan.cropY)
        assertEquals(136, plan.cropSize)
    }

    @Test
    fun `normalizeArgb produces nchw normalized rgb`() {
        // 2x2 image, crop full 2x2
        val red = 0xFFFF0000.toInt()
        val green = 0xFF00FF00.toInt()
        val blue = 0xFF0000FF.toInt()
        val white = 0xFFFFFFFF.toInt()
        val pixels = intArrayOf(red, green, blue, white)
        val out = ImagePreprocessor.normalizeArgb(
            pixels = pixels,
            width = 2,
            height = 2,
            cropX = 0,
            cropY = 0,
            cropSize = 2,
            mean = floatArrayOf(0f, 0f, 0f),
            std = floatArrayOf(1f, 1f, 1f),
        )
        assertEquals(12, out.size) // 3 * 2 * 2
        // NCHW: R plane first
        assertEquals(1f, out[0], 1e-6f) // red pixel R
        assertEquals(0f, out[1], 1e-6f) // green pixel R
        assertEquals(0f, out[2], 1e-6f) // blue pixel R
        assertEquals(1f, out[3], 1e-6f) // white pixel R
        // G plane
        assertEquals(0f, out[4], 1e-6f) // red G
        assertEquals(1f, out[5], 1e-6f) // green G
        // B plane
        assertEquals(0f, out[8], 1e-6f) // red B
        assertEquals(1f, out[10], 1e-6f) // blue B
    }

    @Test
    fun `default preprocessing feeds raw rgb without extra normalization`() {
        val pixels = intArrayOf(
            0xFFFF0000.toInt(),
            0xFF00FF00.toInt(),
            0xFF0000FF.toInt(),
            0xFF808080.toInt(),
        )
        val out = ImagePreprocessor.normalizeArgb(
            pixels = pixels,
            width = 2,
            height = 2,
            cropX = 0,
            cropY = 0,
            cropSize = 2,
        )
        // Pure channel values, no mean/std shift.
        assertEquals(1f, out[0], 1e-6f)
        assertEquals(0f, out[1], 1e-6f)
        assertEquals(128f / 255f, out[3], 1e-6f)
        assertEquals(1f, out[5], 1e-6f)
        assertEquals(1f, out[10], 1e-6f)
    }

    @Test
    fun `normalizeArgb applies mean and std`() {
        val pixel = intArrayOf(0xFF7F7F7F.toInt()) // 127/255 ~= 0.498
        val out = ImagePreprocessor.normalizeArgb(
            pixels = pixel,
            width = 1,
            height = 1,
            cropX = 0,
            cropY = 0,
            cropSize = 1,
            mean = floatArrayOf(0.5f, 0.5f, 0.5f),
            std = floatArrayOf(0.25f, 0.25f, 0.25f),
        )
        val expected = ((127f / 255f) - 0.5f) / 0.25f
        assertEquals(expected, out[0], 1e-5f)
        assertEquals(expected, out[1], 1e-5f)
        assertEquals(expected, out[2], 1e-5f)
    }

    @Test
    fun `normalizeArgb respects crop offset`() {
        // 3x1 image: black, white, black. Crop middle pixel.
        val pixels = intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt())
        val out = ImagePreprocessor.normalizeArgb(
            pixels = pixels,
            width = 3,
            height = 1,
            cropX = 1,
            cropY = 0,
            cropSize = 1,
            mean = floatArrayOf(0f, 0f, 0f),
            std = floatArrayOf(1f, 1f, 1f),
        )
        assertEquals(floatArrayOf(1f, 1f, 1f).toList(), out.toList())
    }
}
