package com.pocketgallery

import androidx.work.WorkInfo
import com.pocketgallery.embedding.isEmbeddingWorkRunning
import com.pocketgallery.embedding.shouldStartEmbeddingPass
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingWorkStateTest {

    @Test
    fun `queued embedding work is replaced so backoff cannot park indexing`() {
        assertTrue(shouldStartEmbeddingPass(listOf(WorkInfo.State.ENQUEUED)))
        assertTrue(shouldStartEmbeddingPass(listOf(WorkInfo.State.BLOCKED)))
        assertTrue(shouldStartEmbeddingPass(emptyList()))
    }

    @Test
    fun `running embedding pass is left alone`() {
        assertFalse(shouldStartEmbeddingPass(listOf(WorkInfo.State.RUNNING)))
        assertFalse(
            shouldStartEmbeddingPass(
                listOf(WorkInfo.State.ENQUEUED, WorkInfo.State.RUNNING),
            ),
        )
    }

    @Test
    fun `finished embedding work allows a fresh pass`() {
        assertTrue(shouldStartEmbeddingPass(listOf(WorkInfo.State.SUCCEEDED)))
        assertTrue(shouldStartEmbeddingPass(listOf(WorkInfo.State.CANCELLED)))
        assertTrue(shouldStartEmbeddingPass(listOf(WorkInfo.State.FAILED)))
    }

    @Test
    fun `only running embedding work shows progress`() {
        assertTrue(isEmbeddingWorkRunning(WorkInfo.State.RUNNING))
        assertFalse(isEmbeddingWorkRunning(WorkInfo.State.ENQUEUED))
        assertFalse(isEmbeddingWorkRunning(WorkInfo.State.BLOCKED))
        assertFalse(isEmbeddingWorkRunning(WorkInfo.State.SUCCEEDED))
    }
}
