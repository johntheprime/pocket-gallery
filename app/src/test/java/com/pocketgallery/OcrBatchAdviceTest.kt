package com.pocketgallery

import com.pocketgallery.data.ocr.OcrBatchAdvice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrBatchAdviceTest {

    @Test
    fun `reminder appears only above 5000 photos`() {
        assertFalse(OcrBatchAdvice.shouldWarn(0))
        assertFalse(OcrBatchAdvice.shouldWarn(5_000))
        assertTrue(OcrBatchAdvice.shouldWarn(5_001))
        assertTrue(OcrBatchAdvice.shouldWarn(12_000))
    }

    @Test
    fun `battery recommendation is over 80 percent`() {
        assertFalse(OcrBatchAdvice.isBatterySufficient(-1))
        assertFalse(OcrBatchAdvice.isBatterySufficient(79))
        assertTrue(OcrBatchAdvice.isBatterySufficient(80))
        assertTrue(OcrBatchAdvice.isBatterySufficient(100))
    }
}
