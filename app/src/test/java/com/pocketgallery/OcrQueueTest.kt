package com.pocketgallery

import com.pocketgallery.data.ocr.OcrQueue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OcrQueueTest {

    @Test
    fun `queue starts from the newest pending photo`() = runBlocking {
        val queue = OcrQueue()
        queue.refresh { listOf(300L, 200L, 100L) }
        assertEquals(300L, queue.next { emptyList() })
        assertEquals(200L, queue.next { emptyList() })
        assertEquals(100L, queue.next { emptyList() })
        assertNull(queue.next { emptyList() })
    }

    @Test
    fun `newly synced photos jump ahead of the older backlog on generation change`() = runBlocking {
        val generation = java.util.concurrent.atomic.AtomicLong(0L)
        val queue = OcrQueue(refreshEvery = 100, generation = { generation.get() })
        queue.refresh { listOf(300L, 200L, 100L) }
        assertEquals(300L, queue.next { emptyList() })
        queue.complete(300L)

        // A sync inserts 500L and 400L and bumps the generation.
        generation.incrementAndGet()
        assertEquals(500L, queue.next { listOf(500L, 400L, 200L, 100L) })
        queue.complete(500L)
        assertEquals(400L, queue.next { emptyList() })
        queue.complete(400L)
        assertEquals(200L, queue.next { emptyList() })
    }

    @Test
    fun `attempted and in-flight ids are never handed out twice`() = runBlocking {
        val queue = OcrQueue(refreshEvery = 100)
        queue.refresh { listOf(30L, 20L, 10L) }
        val first = queue.next { emptyList() }
        assertEquals(30L, first)
        // Refresh while 30L is in-flight: FAILED rows remain pending in DB.
        queue.refresh { listOf(30L, 20L, 10L) }
        assertEquals(20L, queue.next { emptyList() })
        assertEquals(10L, queue.next { emptyList() })
        queue.complete(30L)
        queue.complete(20L)
        queue.complete(10L)
        assertNull(queue.next { listOf(30L, 20L, 10L) })
    }
}
