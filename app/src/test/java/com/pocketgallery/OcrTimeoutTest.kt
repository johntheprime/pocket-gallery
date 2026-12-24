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

    @Test
    fun `parallel pull keeps processing after one item hangs`() = runBlocking {
        val nextId = java.util.concurrent.atomic.AtomicInteger(0)
        val completed = java.util.concurrent.atomic.AtomicInteger(0)
        val done = ParallelBatch.pull(
            workers = 2,
            next = { nextId.getAndIncrement().takeIf { it < 3 } },
        ) { _, item ->
            val bounded = OcrTimeout.run(150L) {
                if (item == 1) awaitCancellation() else delay(10)
            }
            completed.incrementAndGet()
            assertEquals(item != 1, bounded != null)
        }
        assertEquals(3, done)
        assertEquals(3, completed.get())
    }
}
