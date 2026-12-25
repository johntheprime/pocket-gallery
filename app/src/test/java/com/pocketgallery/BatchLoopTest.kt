package com.pocketgallery

import com.pocketgallery.data.ocr.BatchLoop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BatchLoopTest {

    @Test
    fun `stops early when the cancel signal arrives`() = runBlocking {
        val processed = mutableListOf<Int>()
        val done = BatchLoop.forEach(
            items = listOf(1, 2, 3, 4),
            isCancelled = { processed.size >= 2 },
        ) { processed.add(it) }

        assertEquals(listOf(1, 2), processed)
        assertEquals(2, done)
    }

    @Test
    fun `cancellation from a photo propagates instead of being swallowed`() = runBlocking {
        var cancelled = false
        try {
            BatchLoop.forEach(listOf("a", "b", "c")) { item ->
                if (item == "b") throw CancellationException("worker stopped")
            }
        } catch (e: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun `progress is reported after each processed item`() = runBlocking {
        val progress = mutableListOf<Pair<Int, Int>>()
        BatchLoop.forEach(
            items = listOf("a", "b"),
            onProgress = { done, total -> progress.add(done to total) },
        ) { }
        assertEquals(listOf(1 to 2, 2 to 2), progress)
    }

    @Test
    fun `pause between items keeps long batches paced`() = kotlinx.coroutines.test.runTest {
        val processed = mutableListOf<Int>()
        BatchLoop.forEach(
            items = listOf(1, 2, 3),
            pauseBetweenMs = 100,
        ) { item ->
            processed.add(item)
        }
        // Virtual time: 3 items schedule 3 × 100 ms of pauses.
        assertEquals(listOf(1, 2, 3), processed)
        assertEquals(300, testScheduler.currentTime)
    }

    @Test
    fun `thermal cooldown paces a sequential batch`() = kotlinx.coroutines.test.runTest {
        val thermal = com.pocketgallery.data.thermal.ThermalGovernor(
            { com.pocketgallery.data.thermal.ThermalLevel.LIGHT },
        )
        val processed = mutableListOf<Int>()
        BatchLoop.forEach(
            items = listOf(1, 2, 3),
            thermal = thermal,
        ) { item ->
            processed.add(item)
        }
        // Two gaps between three items at the LIGHT cooldown (100 ms each).
        assertEquals(listOf(1, 2, 3), processed)
        assertEquals(200, testScheduler.currentTime)
    }
}
