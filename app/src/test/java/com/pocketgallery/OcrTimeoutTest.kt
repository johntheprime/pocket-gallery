package com.pocketgallery

import com.pocketgallery.data.ocr.OcrTimeout
import com.pocketgallery.data.ocr.ParallelBatch
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrTimeoutTest {

    @Test
    fun `bounded operation returns its result`() = runBlocking {
        assertEquals("ok", OcrTimeout.run(1_000L) { delay(10); "ok" })
    }

    @Test
    fun `hung operation times out and runs the failure callback`() = runBlocking {
        var failed = false
        val result = OcrTimeout.run<Any>(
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
            val bounded = OcrTimeout.run<Any>(150L) {
                if (item == 1) awaitCancellation() else delay(10)
            }
            completed.incrementAndGet()
            assertEquals(item != 1, bounded != null)
        }
        assertEquals(3, done)
        assertEquals(3, completed.get())
    }

    @Test
    fun `non-cooperative blocking call still times out promptly`() = runBlocking {
        val release = java.util.concurrent.CountDownLatch(1)
        val start = System.nanoTime()
        val result = OcrTimeout.run(
            timeoutMs = 200L,
            block = {
                // Simulates native code that ignores coroutine cancellation.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    release.await()
                }
                "late"
            },
        )
        val elapsedMs = (System.nanoTime() - start) / 1_000_000
        release.countDown()
        assertNull(result)
        assertTrue("caller returned in ${elapsedMs}ms (< 2000ms)", elapsedMs < 2_000L)
    }

    @Test
    fun `nullable result is not mistaken for a timeout`() = runBlocking {
        var timedOut = false
        val value: String? = OcrTimeout.run(
            timeoutMs = 1_000L,
            onTimeout = { timedOut = true },
        ) { null }
        assertNull(value)
        assertEquals(false, timedOut)
    }
}
