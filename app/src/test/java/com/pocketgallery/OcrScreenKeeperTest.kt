package com.pocketgallery

import com.pocketgallery.ocr.OcrScreenKeeper
import com.pocketgallery.ocr.ocrDimRemainingMs
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrScreenKeeperTest {

    @Test
    fun `keep-awake budget counts down from the OCR streak start`() {
        val start = 1_000_000L
        assertEquals(OcrScreenKeeper.DIM_AFTER_MS, ocrDimRemainingMs(start, start))
        assertEquals(60_000L, ocrDimRemainingMs(start, start + OcrScreenKeeper.DIM_AFTER_MS - 60_000L))
    }

    @Test
    fun `budget reaches zero at the deadline and never restarts`() {
        val start = 1_000_000L
        assertEquals(0L, ocrDimRemainingMs(start, start + OcrScreenKeeper.DIM_AFTER_MS))
        assertEquals(0L, ocrDimRemainingMs(start, start + OcrScreenKeeper.DIM_AFTER_MS + 60_000L))
    }
}
