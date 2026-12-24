package com.pocketgallery.data.ocr

/**
 * Dynamic newest-first work queue for a resumable OCR pass.
 *
 * Pending ids are loaded from the database in "latest photo first" order. A
 * refresh merges in photos added by a media sync **while** a pass is running,
 * placing them at the front of the queue; rows already processed in this pass
 * ([complete]) or currently held by a worker are never handed out twice.
 *
 * [generation] changes whenever a media sync inserts new rows, so a newly
 * synced photo jumps ahead of the backlog immediately rather than waiting for
 * the current queue to drain. Kept free of Android dependencies for JVM tests.
 */
class OcrQueue(
    private val refreshEvery: Int = 16,
    private val generation: suspend () -> Long = { 0L },
) {

    private val lock = Any()
    private val queue = ArrayDeque<Long>()
    private val inFlight = HashSet<Long>()
    private val attempted = HashSet<Long>()
    private var sinceRefresh = 0
    private var seenGeneration = 0L

    /** Latest snapshot size; used as the initial total for progress reporting. */
    var initialSize: Int = 0
        private set

    /** Reload [load] (must be ordered newest-first) and rebuild the queue. */
    suspend fun refresh(load: suspend () -> List<Long>): Int {
        val fresh = load()
        val gen = generation()
        return synchronized(lock) {
            seenGeneration = gen
            if (initialSize == 0) initialSize = fresh.size
            queue.clear()
            var added = 0
            for (id in fresh) {
                if (id in attempted || id in inFlight) continue
                queue.addLast(id)
                added++
            }
            sinceRefresh = 0
            added
        }
    }

    /**
     * Next id to process, refreshing when a sync changed [generation], the
     * queue is empty, or every [refreshEvery] items. Returns null only when
     * there is no pending work at all.
     */
    suspend fun next(load: suspend () -> List<Long>): Long? {
        val gen = generation()
        val shouldRefresh = synchronized(lock) {
            queue.isEmpty() || sinceRefresh >= refreshEvery || gen != seenGeneration
        }
        if (shouldRefresh) refresh(load)
        return synchronized(lock) {
            val id = queue.removeFirstOrNull() ?: return@synchronized null
            inFlight.add(id)
            sinceRefresh++
            id
        }
    }

    /** Mark an id as handled so a FAILED row is not retried in the same pass. */
    fun complete(id: Long) {
        synchronized(lock) {
            inFlight.remove(id)
            attempted.add(id)
        }
    }

    fun pendingCount(): Int = synchronized(lock) { queue.size }
}
