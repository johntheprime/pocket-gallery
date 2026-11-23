package com.pocketgallery

import com.pocketgallery.data.compress.CompressionMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressionMathTest {

    @Test
    fun `quality ladder stops at floor`() {
        assertEquals(90, CompressionMath.nextQuality(95))
        assertEquals(40, CompressionMath.nextQuality(45))
        assertNull(CompressionMath.nextQuality(40))
    }

    @Test
    fun `downscale keeps aspect ratio and caps longest side`() {
        assertEquals(800 to 600, CompressionMath.downscale(1600, 1200, 800))
        assertEquals(600 to 800, CompressionMath.downscale(1200, 1600, 800))
        // Already smaller → untouched.
        assertEquals(640 to 480, CompressionMath.downscale(640, 480, 800))
        assertEquals(1 to 1, CompressionMath.downscale(3, 1, 1))
    }

    @Test
    fun `sample size is a power of two that keeps decoding above maxDim`() {
        // Decode should not shrink below maxDim.
        assertEquals(1, CompressionMath.sampleSizeFor(2000, 1000, 2048))
        assertEquals(1, CompressionMath.sampleSizeFor(4000, 2000, 2048)) // 4000/2 < 2048
        assertEquals(2, CompressionMath.sampleSizeFor(8000, 4000, 2048)) // 8000/2 ok, /4 not
        assertEquals(2, CompressionMath.sampleSizeFor(4096, 2048, 2048))
        assertEquals(1, CompressionMath.sampleSizeFor(100, 50, 64))
    }

    @Test
    fun `dimension ladder starts at the original then descends`() {
        val ladder = CompressionMath.dimensionsFor(2560)
        // Largest first: the compressor must try the original resolution
        // before downscaling (the old ascending ladder produced 384 px photos).
        assertEquals(2560, ladder.first())
        assertEquals(ladder.sortedDescending(), ladder)
        assertTrue(ladder.drop(1).all { it < 2560 })
    }

    @Test
    fun `ladder handles small and invalid dimensions`() {
        assertEquals(listOf(300), CompressionMath.dimensionsFor(300))
        assertTrue(CompressionMath.dimensionsFor(0).isEmpty())
    }

    @Test
    fun `decode cap bounds huge originals`() {
        // 50 MP originals decode at ≤ 4096 px — no full-size bitmap spike.
        assertEquals(4096, CompressionMath.decodeCap(8000))
        assertEquals(4096, CompressionMath.decodeCap(Int.MAX_VALUE))
        // Small originals are untouched.
        assertEquals(2560, CompressionMath.decodeCap(2560))
        assertEquals(1, CompressionMath.decodeCap(0).coerceAtLeast(1))
    }

    @Test
    fun `huge originals never produce a ladder above the decode cap`() {
        val ladder = CompressionMath.dimensionsFor(CompressionMath.decodeCap(8000))
        assertTrue(ladder.first() <= CompressionMath.MAX_DECODE_DIM)
        assertTrue(ladder.all { it <= CompressionMath.MAX_DECODE_DIM })
    }

    @Test
    fun `ladder can skip rungs above an estimated start dimension`() {
        val ladder = CompressionMath.dimensionsFor(4096, startDim = 1761)
        assertEquals(1761, ladder.first())
        assertTrue(ladder.all { it <= 1761 })
        assertEquals(listOf(1600, 1200, 960, 768, 640, 512, 384), ladder.drop(1))
    }

    @Test
    fun `small targets start at a resolution that can plausibly fit`() {
        // 100 KB on a 16 MP photo: the old ladder decoded 4096 px first.
        val start = CompressionMath.firstDimensionFor(4624, 3472, 100L * 1024)
        assertTrue("start=$start", start in 1200..2200)
        assertTrue(start < 4096)
    }

    @Test
    fun `large targets keep the original resolution`() {
        assertEquals(4624, CompressionMath.firstDimensionFor(4624, 3472, 20L * 1024 * 1024))
    }

    @Test
    fun `start dimension never exceeds the source or goes below one`() {
        assertEquals(640, CompressionMath.firstDimensionFor(640, 480, 50L * 1024 * 1024))
        assertTrue(CompressionMath.firstDimensionFor(640, 480, 1) >= 1)
        assertEquals(1, CompressionMath.firstDimensionFor(0, 0, 100L * 1024))
    }

    @Test
    fun `parallel compression scales with cores but stays memory-safe`() {
        assertEquals(1, CompressionMath.parallelWorkers(cores = 1))
        assertEquals(1, CompressionMath.parallelWorkers(cores = 2))
        assertEquals(2, CompressionMath.parallelWorkers(cores = 4))
        assertEquals(3, CompressionMath.parallelWorkers(cores = 8))
        assertEquals(3, CompressionMath.parallelWorkers(cores = 16))
        // Low-RAM devices never run two bitmap pipelines at once.
        assertEquals(1, CompressionMath.parallelWorkers(cores = 8, lowRam = true))
    }
}
