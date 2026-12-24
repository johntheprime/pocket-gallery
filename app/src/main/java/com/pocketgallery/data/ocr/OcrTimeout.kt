package com.pocketgallery.data.ocr

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Bounds a single OCR operation so a hung native/IO call cannot block a batch
 * worker forever.
 *
 * The work runs on its own daemon thread under its own [Job] and reports to a
 * deferred result, so a timeout returns to the caller **immediately** even when
 * native code ignores coroutine cancellation inside a `withContext` block (plain
 * `withTimeout` would still suspend until that block exits). On timeout [job] is
 * cancelled (cooperative `ensureActive()` checks abort promptly), [onTimeout]
 * runs in a `NonCancellable` context and null is returned. A legitimate nullable
 * result from [block] is wrapped in [Result] and never mistaken for a timeout.
 */
object OcrTimeout {

    suspend fun <T> run(
        timeoutMs: Long,
        onTimeout: suspend () -> Unit = {},
        block: suspend () -> T,
    ): T? {
        val result = CompletableDeferred<Result<T>>()
        val job = Job()
        val thread = Thread({
            try {
                val value = runBlocking(job) { block() }
                result.complete(Result.success(value))
            } catch (t: Throwable) {
                result.complete(Result.failure(t))
            }
        }, "ocr-bounded")
        thread.isDaemon = true
        try {
            thread.start()
            val completed = withTimeoutOrNull(timeoutMs) { result.await() }
            if (completed == null) {
                job.cancel()
                thread.interrupt()
                withContext(NonCancellable) { onTimeout() }
                return null
            }
            return completed.getOrThrow()
        } finally {
            if (thread.isAlive) {
                job.cancel()
                thread.interrupt()
            }
        }
    }
}
