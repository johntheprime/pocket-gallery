package com.pocketgallery.data.ocr

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Bounds a single OCR operation so a hung native/IO call cannot block a batch
 * worker forever. On timeout [onTimeout] persists the failed status with a
 * non-cancellable context and null is returned to the caller.
 */
object OcrTimeout {

    suspend fun <T> run(
        timeoutMs: Long,
        onTimeout: suspend () -> Unit = {},
        block: suspend () -> T,
    ): T? = try {
        withTimeout(timeoutMs) { block() }
    } catch (e: TimeoutCancellationException) {
        onTimeout()
        null
    }
}
