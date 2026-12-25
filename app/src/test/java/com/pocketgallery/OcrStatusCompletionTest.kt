package com.pocketgallery

import com.pocketgallery.data.model.OcrStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrStatusCompletionTest {

    @Test
    fun `text and no-text OCR results both count as complete`() {
        assertTrue(OcrStatus.DONE.isComplete)
        // No text (or only filtered watermark lines) finishes as WATERMARK_ONLY.
        assertTrue(OcrStatus.WATERMARK_ONLY.isComplete)
    }

    @Test
    fun `unfinished and failed OCR rows are not complete`() {
        assertFalse(OcrStatus.NOT_RUN.isComplete)
        assertFalse(OcrStatus.RUNNING.isComplete)
        assertFalse(OcrStatus.FAILED.isComplete)
    }
}
