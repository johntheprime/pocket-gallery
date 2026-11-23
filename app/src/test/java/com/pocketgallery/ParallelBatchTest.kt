package com.pocketgallery

import com.pocketgallery.data.ocr.ParallelBatch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ParallelBatchTest {

    @Test
    fun `four workers overlap independent delays`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val workersUsed = Collections.synchronizedSet(mutableSetOf<Int>())
        val start = currentTime
        val done = ParallelBatch.forEach(
            items = (1..12).toList(),
            workers = 4,
            dispatcher = dispatcher,
            process = { worker, _ ->
                workersUsed.add(worker)
                delay(100)
            },
        )

        assertEquals(12, done)
        assertEquals(4, workersUsed.size)
        // Serial would be 1200ms; with four workers the critical path is 300ms.
        assertTrue("scan took ${currentTime - start}ms", currentTime - start <= 400L)
    }

    @Test
    fun `progress callbacks stay monotonic`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val progress = Collections.synchronizedList(mutableListOf<Int>())
        val done = ParallelBatch.forEach(
            items = (1..9).toList(),
            workers = 3,
            dispatcher = dispatcher,
            onProgress = { done, _ -> progress.add(done) },
            process = { _, _ -> delay(10) },
        )

        assertEquals(9, done)
        assertEquals((1..9).toList(), progress.toList())
    }

    @Test
    fun `cancellation stops after in-flight items`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val started = AtomicInteger(0)
        val done = ParallelBatch.forEach(
            items = (1..20).toList(),
            workers = 4,
            dispatcher = dispatcher,
            isCancelled = { started.get() >= 6 },
            process = { _, _ ->
                started.incrementAndGet()
                delay(10)
            },
        )

        assertEquals(started.get(), done)
        assertTrue("cancelled too late: $done", done <= 9)
    }

    @Test
    fun `worker count is clamped to item count`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val workersUsed = Collections.synchronizedSet(mutableSetOf<Int>())
        ParallelBatch.forEach(
            items = listOf(1, 2, 3),
            workers = 10,
            dispatcher = dispatcher,
            process = { worker, _ ->
                workersUsed.add(worker)
                delay(1)
            },
        )
        assertEquals((0..2).toSet(), workersUsed.toSet())
    }
}
