package com.pocketgallery

import com.pocketgallery.data.ocr.OcrTimeout
import com.pocketgallery.data.ocr.ParallelBatch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrTimeoutTest {

    @Test
    fun `bounded operation returns its result`() = runBlocking {
        assertEquals("ok", OcrTimeout.run(1_000L) { delay(10); "ok" })
    }

    @Test
    fun `hung operation times out and runs the failure callback`() = runBlocking {
        var failed = false
        val result = OcrTimeout.run(
            timeoutMs = 150L,
            onTimeout = { failed = true },
        ) { awaitCancellation() }
        assertNull(result)
        assertEquals(true, failed)
    }
}
