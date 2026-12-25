package com.pocketgallery

import androidx.work.WorkInfo
import com.pocketgallery.ocr.OcrScanWorker
import com.pocketgallery.ocr.isActiveAutomaticOcr
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoOcrWorkStateTest {

    private val autoTag = setOf(OcrScanWorker.TAG_AUTO)

    @Test
    fun `active automatically started OCR is detected`() {
        assertTrue(isActiveAutomaticOcr(WorkInfo.State.ENQUEUED, autoTag))
        assertTrue(isActiveAutomaticOcr(WorkInfo.State.RUNNING, autoTag))
        assertTrue(isActiveAutomaticOcr(WorkInfo.State.BLOCKED, autoTag))
    }

    @Test
    fun `manual OCR without the auto tag is never cancelled by the switch`() {
        assertFalse(isActiveAutomaticOcr(WorkInfo.State.ENQUEUED, emptySet()))
        assertFalse(isActiveAutomaticOcr(WorkInfo.State.RUNNING, setOf("manual")))
    }

    @Test
    fun `finished or cancelled automatic OCR is not active`() {
        assertFalse(isActiveAutomaticOcr(WorkInfo.State.SUCCEEDED, autoTag))
        assertFalse(isActiveAutomaticOcr(WorkInfo.State.FAILED, autoTag))
        assertFalse(isActiveAutomaticOcr(WorkInfo.State.CANCELLED, autoTag))
    }
}
