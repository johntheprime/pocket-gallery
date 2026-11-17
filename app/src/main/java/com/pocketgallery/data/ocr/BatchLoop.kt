package com.pocketgallery.data.ocr

import kotlinx.coroutines.delay

/**
 * Shared batch loop for manual scans (OCR now, compress/rules later).
 *
 * [isCancelled] is checked before every item so a WorkManager stop request
 * takes effect within one photo. Cancellation surfaces as
 * `CancellationException` from [process]; it is deliberately **not** caught
 * here. Wrapping the body in `runCatching` in the old scan loop swallowed it,
 * so a "cancelled" scan kept iterating every pending photo and the foreground
 * notification never stopped (reported "cancel does not work").
 *
 * @return number of items processed (before an early stop).
 */
object BatchLoop {

    suspend fun <T> forEach(
        items: List<T>,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        /** Pause after each item; keeps the device responsive in long batches. */
        pauseBetweenMs: Long = 0,
        process: suspend (T) -> Unit,
    ): Int {
        var done = 0
        for (item in items) {
            if (isCancelled()) break
            process(item)
            done++
            onProgress(done, items.size)
            if (pauseBetweenMs > 0) delay(pauseBetweenMs)
        }
        return done
    }
}
