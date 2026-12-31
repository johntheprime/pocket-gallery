package com.pocketgallery

import com.pocketgallery.data.embedding.RegionCrop
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionCropTest {

    @Test
    fun `fit letterboxes a landscape image inside a square canvas`() {
        val fit = RegionCrop.fit(canvasWidth = 400f, canvasHeight = 400f, imageWidth = 200, imageHeight = 100)
        checkNotNull(fit)
        assertEquals(0f, fit.left, 0.001f)
        assertEquals(100f, fit.top, 0.001f)
        assertEquals(400f, fit.width, 0.001f)
        assertEquals(200f, fit.height, 0.001f)
    }

    @Test
    fun `fit letterboxes a portrait image and rejects invalid inputs`() {
        val fit = RegionCrop.fit(canvasWidth = 400f, canvasHeight = 400f, imageWidth = 100, imageHeight = 200)
        checkNotNull(fit)
        assertEquals(100f, fit.left, 0.001f)
        assertEquals(0f, fit.top, 0.001f)
        assertEquals(200f, fit.width, 0.001f)
        assertEquals(400f, fit.height, 0.001f)
        assertNull(RegionCrop.fit(0f, 400f, 100, 100))
        assertNull(RegionCrop.fit(400f, 400f, 0, 100))
    }

    @Test
    fun `drag normalizes both directions and clamps to image bounds`() {
        val fit = RegionCrop.Fit(left = 50f, top = 0f, width = 200f, height = 100f)
        val forward = RegionCrop.fromDrag(100f, 25f, 200f, 75f, fit)
        checkNotNull(forward)
        assertEquals(0.25f, forward.left, 0.001f)
        assertEquals(0.25f, forward.top, 0.001f)
        assertEquals(0.75f, forward.right, 0.001f)
        assertEquals(0.75f, forward.bottom, 0.001f)
        assertTrue(forward.valid)

        val reversed = RegionCrop.fromDrag(200f, 75f, 100f, 25f, fit)
        assertEquals(forward, reversed)

        val clamped = RegionCrop.fromDrag(50f, 0f, 999f, 999f, fit)
        checkNotNull(clamped)
        assertEquals(0f, clamped.left, 0.001f)
        assertEquals(0f, clamped.top, 0.001f)
        assertEquals(1f, clamped.right, 0.001f)
        assertEquals(1f, clamped.bottom, 0.001f)
    }

    @Test
    fun `drag rejects taps outside the image and tiny slivers`() {
        val fit = RegionCrop.Fit(left = 50f, top = 0f, width = 200f, height = 100f)
        assertNull(RegionCrop.fromDrag(20f, 20f, 120f, 80f, fit))
        assertNull(RegionCrop.fromDrag(100f, 20f, 103f, 25f, fit))
        val thin = RegionCrop.fromDrag(100f, 20f, 190f, 21f, fit)
        assertNull(thin)
    }

    @Test
    fun `norm rect enforces minimum extent on both axes`() {
        assertTrue(RegionCrop.NormRect(0.2f, 0.2f, 0.5f, 0.5f).valid)
        assertFalse(RegionCrop.NormRect(0.2f, 0.2f, 0.21f, 0.5f).valid)
        assertFalse(RegionCrop.NormRect(0.2f, 0.2f, 0.5f, 0.21f).valid)
        assertFalse(RegionCrop.NormRect(-0.1f, 0.2f, 0.5f, 0.5f).valid)
    }

    @Test
    fun `pixel bounds map normalized rect onto upright bitmap with at least one pixel`() {
        val rect = RegionCrop.NormRect(0.25f, 0.5f, 0.75f, 1f)
        assertArrayEquals(intArrayOf(250, 500, 750, 1000), RegionCrop.pixelBounds(rect, 1000, 1000))
        val tiny = RegionCrop.NormRect(0f, 0f, 0.001f, 0.001f)
        assertArrayEquals(intArrayOf(0, 0, 1, 1), RegionCrop.pixelBounds(tiny, 100, 100))
        val edge = RegionCrop.NormRect(0.99f, 0.99f, 1f, 1f)
        assertArrayEquals(intArrayOf(98, 98, 99, 99), RegionCrop.pixelBounds(edge, 99, 99))
    }

    @Test
    fun `coverRect maps upright selection onto a square center-cropped thumbnail`() {
        // 2:1 landscape: only the center 50% of width is visible in a square cover thumbnail.
        val center = RegionCrop.NormRect(0.25f, 0.2f, 0.75f, 0.8f)
        assertEquals(0f, RegionCrop.coverRect(center, 200, 100).left, 0.001f)
        assertEquals(1f, RegionCrop.coverRect(center, 200, 100).right, 0.001f)
        assertEquals(0.2f, RegionCrop.coverRect(center, 200, 100).top, 0.001f)
        assertEquals(0.8f, RegionCrop.coverRect(center, 200, 100).bottom, 0.001f)

        // 1:2 portrait: only the center 50% of height is visible; width is unchanged.
        assertEquals(0.25f, RegionCrop.coverRect(center, 100, 200).left, 0.001f)
        assertEquals(0.75f, RegionCrop.coverRect(center, 100, 200).right, 0.001f)
        assertEquals(0f, RegionCrop.coverRect(center, 100, 200).top, 0.001f)
        assertEquals(1f, RegionCrop.coverRect(center, 100, 200).bottom, 0.001f)
    }
}
