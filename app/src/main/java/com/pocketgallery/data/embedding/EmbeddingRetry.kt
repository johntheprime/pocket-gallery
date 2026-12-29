package com.pocketgallery.data.embedding

/**
 * Retry policy for photos the pipeline cannot embed. A failure is retried when
 * the photo's bytes changed since the attempt, or while fewer than
 * [MAX_ATTEMPTS] consecutive attempts failed; after that the photo is skipped
 * until it is edited or the index is rebuilt. Without this cap a single
 * unreadable file keeps `pendingCount()` above zero and restarts a scan on
 * every launch.
 */
object EmbeddingRetry {

    /** Consecutive failures before a photo is parked. */
    const val MAX_ATTEMPTS = 3

    /** Mirrors the SQL in `EmbeddingDao.pendingPhotoIdsBefore` / `pendingCount`. */
    fun shouldRetry(attempts: Int, lastAttemptMs: Long, dateModifiedMs: Long): Boolean =
        attempts < MAX_ATTEMPTS || lastAttemptMs < dateModifiedMs
}
