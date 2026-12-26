package com.pocketgallery

import com.pocketgallery.data.media.WriteRequests
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WriteRequestsTest {

    @Test
    fun `chunk size stays under Binder budget and Android 16 uri cap`() {
        assertTrue(WriteRequests.MAX_URIS_PER_REQUEST in 1..2000)
    }

    @Test
    fun `empty input has no requests`() {
        val none = WriteRequests.chunks(emptyList<Int>())
        assertTrue(none.isEmpty())
    }

    @Test
    fun `small batches stay in a single request`() {
        assertEquals(listOf(listOf(7)), WriteRequests.chunks(listOf(7)))
        val exact = (1..WriteRequests.MAX_URIS_PER_REQUEST).toList()
        val chunks = WriteRequests.chunks(exact)
        assertEquals(1, chunks.size)
        assertEquals(exact, chunks.single())
    }

    @Test
    fun `oversized batches split at the MediaStore limit in order`() {
        val total = 20_526
        val ids = (1..total).toList()
        val chunks = WriteRequests.chunks(ids)

        assertEquals(21, chunks.size)
        assertTrue(chunks.all { it.size <= WriteRequests.MAX_URIS_PER_REQUEST })
        assertEquals(WriteRequests.MAX_URIS_PER_REQUEST, chunks.first().size)
        assertEquals(526, chunks.last().size)
        // Order and coverage must be preserved: chunk grants accumulate per URI.
        assertEquals(ids, chunks.flatten())
    }

    @Test
    fun `one over the limit becomes two requests`() {
        val ids = (1..(WriteRequests.MAX_URIS_PER_REQUEST + 1)).toList()
        val chunks = WriteRequests.chunks(ids)
        assertEquals(2, chunks.size)
        assertEquals(WriteRequests.MAX_URIS_PER_REQUEST, chunks[0].size)
        assertEquals(listOf(WriteRequests.MAX_URIS_PER_REQUEST + 1), chunks[1])
    }
}
