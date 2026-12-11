package com.pocketgallery

import com.pocketgallery.data.embedding.EmbeddingRetry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingRetryTest {

    @Test
    fun `fresh failure is retried`() {
        assertTrue(EmbeddingRetry.shouldRetry(attempts = 1, lastAttemptMs = 100, dateModifiedMs = 50))
    }

    @Test
    fun `attempts below the cap keep retrying`() {
        val lastAttempt = 1_000L
        assertTrue(EmbeddingRetry.shouldRetry(EmbeddingRetry.MAX_ATTEMPTS - 1, lastAttempt, dateModifiedMs = 500))
    }

    @Test
    fun `parked failure is skipped until the photo changes`() {
        val lastAttempt = 1_000L
        assertFalse(EmbeddingRetry.shouldRetry(EmbeddingRetry.MAX_ATTEMPTS, lastAttempt, dateModifiedMs = 500))
        // Edited/re-compressed after the failed attempt -> retry once more.
        assertTrue(EmbeddingRetry.shouldRetry(EmbeddingRetry.MAX_ATTEMPTS, lastAttempt, dateModifiedMs = 1_500))
    }

    @Test
    fun `failed attempts after the photo was modified are parked again`() {
        assertFalse(
            EmbeddingRetry.shouldRetry(
                attempts = EmbeddingRetry.MAX_ATTEMPTS + 1,
                lastAttemptMs = 2_000,
                dateModifiedMs = 1_500,
            ),
        )
    }
}
