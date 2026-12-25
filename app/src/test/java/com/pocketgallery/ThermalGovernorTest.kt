package com.pocketgallery

import com.pocketgallery.data.ocr.ParallelBatch
import com.pocketgallery.data.thermal.ThermalGovernor
import com.pocketgallery.data.thermal.ThermalLevel
import com.pocketgallery.data.thermal.ThermalPolicy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.ArrayDeque
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class)
class ThermalGovernorTest {

    @Test
    fun `thermal policy caps workers and adds cooldowns as heat rises`() {
        val none = ThermalPolicy.budget(ThermalLevel.NONE, maxWorkers = 2)
        assertEquals(2, none.maxWorkers)
        assertEquals(0L, none.pauseBetweenMs)
        assertFalse(none.paused)

        val light = ThermalPolicy.budget(ThermalLevel.LIGHT, maxWorkers = 2)
        assertEquals(1, light.maxWorkers)
        assertEquals(100L, light.pauseBetweenMs)
        assertFalse(light.paused)

        val moderate = ThermalPolicy.budget(ThermalLevel.MODERATE, maxWorkers = 2)
        assertEquals(1, moderate.maxWorkers)
        assertEquals(400L, moderate.pauseBetweenMs)

        val severe = ThermalPolicy.budget(ThermalLevel.SEVERE, maxWorkers = 2)
        assertEquals(1, severe.maxWorkers)
        assertEquals(1_500L, severe.pauseBetweenMs)

        for (status in listOf(
            ThermalLevel.CRITICAL,
            ThermalLevel.EMERGENCY,
            ThermalLevel.SHUTDOWN,
        )) {
            val paused = ThermalPolicy.budget(status, maxWorkers = 2)
            assertEquals(0, paused.maxWorkers)
            assertTrue(paused.paused)
        }
    }

    @Test
    fun `light thermal pressure retires extra workers and cools down between items`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val governor = ThermalGovernor({ ThermalLevel.LIGHT })
        val workersUsed = Collections.synchronizedSet(mutableSetOf<Int>())
        val start = currentTime
        val done = ParallelBatch.forEach(
            items = listOf(1, 2, 3, 4),
            workers = 2,
            dispatcher = dispatcher,
            thermal = governor,
        ) { worker, _ ->
            workersUsed.add(worker)
        }

        assertEquals(4, done)
        assertEquals(setOf(0), workersUsed.toSet())
        // Three gaps between four items; no trailing cooldown after the last.
        assertEquals(300L, currentTime - start)
    }

    @Test
    fun `pull paces items under thermal pressure without dropping work`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val governor = ThermalGovernor({ ThermalLevel.LIGHT })
        val queue = ArrayDeque(listOf(1, 2, 3))
        val start = currentTime
        val done = ParallelBatch.pull(
            workers = 2,
            dispatcher = dispatcher,
            thermal = governor,
            next = { queue.pollFirst() },
        ) { _, _ -> }

        assertEquals(3, done)
        assertEquals(200L, currentTime - start)
    }

    @Test
    fun `critical heat pauses the batch until the device cools`() = runTest {
        var status = ThermalLevel.CRITICAL
        var waits = 0
        val governor = ThermalGovernor(
            status = { status },
            pollIntervalMs = 1_000L,
        )
        val cooling = launch {
            delay(2_500L)
            status = ThermalLevel.NONE
        }
        val processed = mutableListOf<Int>()
        val start = currentTime
        val done = ParallelBatch.forEach(
            items = listOf(1, 2, 3),
            workers = 2,
            dispatcher = UnconfinedTestDispatcher(testScheduler),
            thermal = governor,
            onWait = { waits++ },
        ) { _, item -> processed.add(item) }

        cooling.join()
        assertEquals(3, done)
        assertEquals(listOf(1, 2, 3), processed.toList())
        assertTrue("expected thermal waits, got $waits", waits > 0)
        assertTrue("resumed before cooldown", currentTime - start >= 2_500L)
    }

    @Test
    fun `critical wait observes cancellation promptly`() = runTest {
        val governor = ThermalGovernor(
            status = { ThermalLevel.CRITICAL },
            pollIntervalMs = 1_000L,
        )
        var cancelled = false
        val stop = launch {
            delay(500L)
            cancelled = true
        }
        val ready = governor.ready(0, 1, isCancelled = { cancelled })
        stop.join()

        assertFalse(ready)
        assertTrue(currentTime >= 500L)
    }
}
