package com.pocketgallery

import com.pocketgallery.data.embedding.SimilarityBands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimilarityBandsTest {

    private fun entry(id: Long, score: Float) = SimilarityBands.Entry(id, score)

    @Test
    fun `scores map to their 10 percent decile`() {
        assertEquals(90, SimilarityBands.bandStart(1f))
        assertEquals(90, SimilarityBands.bandStart(0.937f))
        assertEquals(80, SimilarityBands.bandStart(0.80f))
        assertEquals(70, SimilarityBands.bandStart(0.7999f))
        assertEquals(50, SimilarityBands.bandStart(0.5f))
        assertEquals(0, SimilarityBands.bandStart(0f))
    }

    @Test
    fun `groups descend by band and keep order inside a band`() {
        val bands = SimilarityBands.group(
            listOf(
                entry(1L, 0.94f),
                entry(2L, 0.82f),
                entry(3L, 0.98f),
                entry(4L, 0.71f),
                entry(5L, 0.83f),
            ),
        )
        assertEquals(listOf(90, 80, 70), bands.map { it.startPercent })
        assertEquals(listOf(90, 100), listOf(bands[0].startPercent, bands[0].endPercent))
        assertEquals(listOf(1L, 3L), bands[0].entries.map { it.item })
        assertEquals(listOf(2L, 5L), bands[1].entries.map { it.item })
        assertEquals(listOf(4L), bands[2].entries.map { it.item })
    }

    @Test
    fun `a single item still yields its band`() {
        val bands = SimilarityBands.group(listOf(entry(7L, 0.66f)))
        assertEquals(1, bands.size)
        assertEquals(60, bands[0].startPercent)
        assertEquals(1, bands[0].count)
    }

    @Test
    fun `non-finite and non-positive scores are dropped`() {
        val bands = SimilarityBands.group(
            listOf(
                entry(1L, Float.NaN),
                entry(2L, Float.POSITIVE_INFINITY),
                entry(3L, 0f),
                entry(4L, 0.9f),
            ),
        )
        assertEquals(listOf(4L), bands.flatMap { band -> band.entries.map { it.item } })
    }

    @Test
    fun `bands below the default confidence are folded`() {
        fun band(start: Int) = SimilarityBands.Band(start, start + 10, emptyList<SimilarityBands.Entry<Long>>())

        // Default 83%: 70-80 and below fold, 80-90 straddles and stays open.
        assertTrue(SimilarityBands.isFolded(band(70), thresholdPercent = 83))
        assertTrue(SimilarityBands.isFolded(band(10), thresholdPercent = 83))
        assertFalse(SimilarityBands.isFolded(band(80), thresholdPercent = 83))
        assertFalse(SimilarityBands.isFolded(band(90), thresholdPercent = 83))
        // Default 90%: the 80-90 band is entirely below it.
        assertTrue(SimilarityBands.isFolded(band(80), thresholdPercent = 90))
        // Default 50%: nothing is folded.
        assertFalse(SimilarityBands.isFolded(band(50), thresholdPercent = 50))
        // Out-of-range thresholds are clamped to 0..100.
        assertTrue(SimilarityBands.isFolded(band(90), thresholdPercent = 150))
        assertFalse(SimilarityBands.isFolded(band(90), thresholdPercent = -20))
    }
}
