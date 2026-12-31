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

    // Fit 200x200 for a square image: canvas px == 2 * normalized coordinate.
    private val squareFit = RegionCrop.Fit(0f, 0f, 200f, 200f)
    private val box = RegionCrop.NormRect(0.2f, 0.2f, 0.6f, 0.6f)

    private fun assertRect(expected: RegionCrop.NormRect, actual: RegionCrop.NormRect) {
        assertEquals(expected.left, actual.left, 0.0001f)
        assertEquals(expected.top, actual.top, 0.0001f)
        assertEquals(expected.right, actual.right, 0.0001f)
        assertEquals(expected.bottom, actual.bottom, 0.0001f)
    }

    @Test
    fun `handleAt distinguishes corners edges move and outside`() {
        // box in px: (40,40) .. (120,120)
        assertEquals(RegionCrop.Handle.NW, RegionCrop.handleAt(42f, 42f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.NE, RegionCrop.handleAt(118f, 42f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.SW, RegionCrop.handleAt(42f, 118f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.SE, RegionCrop.handleAt(118f, 118f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.N, RegionCrop.handleAt(80f, 40f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.S, RegionCrop.handleAt(80f, 120f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.W, RegionCrop.handleAt(40f, 80f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.E, RegionCrop.handleAt(120f, 80f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.MOVE, RegionCrop.handleAt(80f, 80f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.NONE, RegionCrop.handleAt(160f, 80f, box, squareFit, 12f))
        assertEquals(RegionCrop.Handle.NONE, RegionCrop.handleAt(80f, 160f, box, squareFit, 12f))
        // Within the grab band just outside an edge still hits that edge.
        assertEquals(RegionCrop.Handle.E, RegionCrop.handleAt(128f, 80f, box, squareFit, 12f))
        // A small box is movable everywhere inside instead of colliding handles.
        val small = RegionCrop.NormRect(0.2f, 0.2f, 0.26f, 0.26f)
        assertEquals(RegionCrop.Handle.MOVE, RegionCrop.handleAt(43f, 43f, small, squareFit, 12f))
    }

    @Test
    fun `move translates the whole box up down left right and clamps to image`() {
        val moved = RegionCrop.adjust(box, RegionCrop.Handle.MOVE, dx = 0.1f, dy = -0.05f)
        assertRect(RegionCrop.NormRect(0.3f, 0.15f, 0.7f, 0.55f), moved)
        val clamped = RegionCrop.adjust(box, RegionCrop.Handle.MOVE, dx = 9f, dy = -9f)
        assertRect(RegionCrop.NormRect(0.6f, 0f, 1f, 0.4f), clamped)
        val clampedLeft = RegionCrop.adjust(box, RegionCrop.Handle.MOVE, dx = -9f, dy = 9f)
        assertRect(RegionCrop.NormRect(0f, 0.6f, 0.4f, 1f), clampedLeft)
    }

    @Test
    fun `corner and edge handles resize only the grabbed sides with min extent`() {
        val se = RegionCrop.adjust(box, RegionCrop.Handle.SE, dx = 0.2f, dy = 0.1f)
        assertRect(RegionCrop.NormRect(0.2f, 0.2f, 0.8f, 0.7f), se)
        val nw = RegionCrop.adjust(box, RegionCrop.Handle.NW, dx = -0.1f, dy = -0.1f)
        assertRect(RegionCrop.NormRect(0.1f, 0.1f, 0.6f, 0.6f), nw)
        val north = RegionCrop.adjust(box, RegionCrop.Handle.N, dx = 0.5f, dy = -0.1f)
        assertRect(RegionCrop.NormRect(0.2f, 0.1f, 0.6f, 0.6f), north)
        val east = RegionCrop.adjust(box, RegionCrop.Handle.E, dx = 0.5f, dy = 0.5f)
        assertRect(RegionCrop.NormRect(0.2f, 0.2f, 1f, 0.6f), east)
        // Collapsing a corner stops at MIN_EXTENT instead of inverting the box.
        val collapsed = RegionCrop.adjust(box, RegionCrop.Handle.NW, dx = 9f, dy = 9f)
        assertEquals(0.6f - RegionCrop.MIN_EXTENT, collapsed.left, 0.001f)
        assertEquals(0.6f - RegionCrop.MIN_EXTENT, collapsed.top, 0.001f)
        assertTrue(collapsed.valid)
    }

    @Test
    fun `normalizedDelta converts canvas pixels through the letterbox fit`() {
        val letterbox = RegionCrop.Fit(left = 50f, top = 0f, width = 200f, height = 100f)
        val (dx, dy) = RegionCrop.normalizedDelta(100f, 25f, 150f, 50f, letterbox)
        assertEquals(0.25f, dx, 0.001f)
        assertEquals(0.25f, dy, 0.001f)
        assertEquals(0f to 0f, RegionCrop.normalizedDelta(0f, 0f, 10f, 10f, RegionCrop.Fit(0f, 0f, 0f, 0f)))
    }
}
