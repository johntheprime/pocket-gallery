package com.pocketgallery.data.ocr

import com.pocketgallery.data.thermal.ThermalGovernor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs an independent per-item job on a small fixed pool of coroutines.
 *
 * OCR (and other batch work) is IO/native-bound: each photo can be recognised
 * without touching another photo's state, so a serial loop wastes most of the
 * device's cores on a 10k-photo scan. Workers pull the next index from an
 * [AtomicInteger], so there is no shared cursor to lock and no item is handled
 * twice.
 *
 * When a [thermal] governor is supplied, it caps active workers and adds
 * cooldowns between photos as Android reports heat, and pauses the batch at
 * critical thermal levels. Workers above the current cap retire for the rest
 * of the pass; remaining workers pick up their items.
 *
 * Cancellation is checked before every item and [ensureActive] rethrows a
 * coroutine cancellation immediately; neither is swallowed here. Progress is
 * serialised with a mutex so callbacks always arrive in increasing `done`
 * order even though workers finish out of order.
 */
object ParallelBatch {

    const val DEFAULT_WORKERS = 4

    suspend fun <T> forEach(
        items: List<T>,
        workers: Int = DEFAULT_WORKERS,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        thermal: ThermalGovernor? = null,
        onWait: () -> Unit = {},
        /** Park surplus workers until capacity returns instead of retiring them. */
        parkSurplus: Boolean = false,
        process: suspend (worker: Int, item: T) -> Unit,
    ): Int = coroutineScope {
        if (items.isEmpty()) return@coroutineScope 0
        val poolSize = workers.coerceIn(1, items.size)
        val next = AtomicInteger(0)
        val completed = AtomicInteger(0)
        val progressLock = Mutex()

        val jobs = List(poolSize) { worker ->
            async(dispatcher) {
                var processedAny = false
                while (true) {
                    ensureActive()
                    if (isCancelled()) break
                    if (thermal != null) {
                        val ready = if (parkSurplus) {
                            thermal.awaitTurn(worker, poolSize, isCancelled, onWait)
                        } else {
                            thermal.ready(worker, poolSize, isCancelled, onWait)
                        }
                        if (!ready) break
                    }
                    val index = next.getAndIncrement()
                    if (index >= items.size) break
                    if (thermal != null &&
                        !thermal.coolDown(processedAny, poolSize, isCancelled, onWait)
                    ) {
                        break
                    }
                    process(worker, items[index])
                    processedAny = true
                    val done = completed.incrementAndGet()
                    progressLock.withLock { onProgress(done, items.size) }
                }
            }
        }
        jobs.awaitAll()
        completed.get()
    }

    /**
     * Same small fixed pool, but workers pull their next item from [next] until
     * it returns null. Used by the OCR scan queue so newly synced photos can
     * jump ahead of the backlog while a pass is already running.
     */
    suspend fun <T> pull(
        workers: Int = DEFAULT_WORKERS,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        isCancelled: () -> Boolean = { false },
        onProgress: (done: Int) -> Unit = {},
        thermal: ThermalGovernor? = null,
        onWait: () -> Unit = {},
        next: suspend () -> T?,
        process: suspend (worker: Int, item: T) -> Unit,
    ): Int = coroutineScope {
        val poolSize = workers.coerceAtLeast(1)
        val completed = AtomicInteger(0)
        val progressLock = Mutex()

        val jobs = List(poolSize) { worker ->
            async(dispatcher) {
                var processedAny = false
                while (true) {
                    ensureActive()
                    if (isCancelled()) break
                    if (thermal != null &&
                        !thermal.ready(worker, poolSize, isCancelled, onWait)
                    ) {
                        break
                    }
                    val item = next() ?: break
                    if (isCancelled()) break
                    if (thermal != null &&
                        !thermal.coolDown(processedAny, poolSize, isCancelled, onWait)
                    ) {
                        break
                    }
                    process(worker, item)
                    processedAny = true
                    val done = completed.incrementAndGet()
                    progressLock.withLock { onProgress(done) }
                }
            }
        }
        jobs.awaitAll()
        completed.get()
    }
}
