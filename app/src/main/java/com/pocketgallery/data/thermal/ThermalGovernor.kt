package com.pocketgallery.data.thermal

import kotlinx.coroutines.delay

/**
 * Framework-free copy of PowerManager's `THERMAL_STATUS_*` values. Keeping
 * them as plain ints lets the throttling policy run in JVM unit tests.
 */
object ThermalLevel {
    const val NONE = 0
    const val LIGHT = 1
    const val MODERATE = 2
    const val SEVERE = 3
    const val CRITICAL = 4
    const val EMERGENCY = 5
    const val SHUTDOWN = 6
}

/** How a batch should run at the current thermal level. */
data class ThermalBudget(
    /** Maximum concurrent workers; 0 means pause all work until cooled. */
    val maxWorkers: Int,
    /** Idle gap between processed items (never added after the last item). */
    val pauseBetweenMs: Long,
) {
    val paused: Boolean get() = maxWorkers <= 0
}

/**
 * Maps Android thermal pressure to batch concurrency and cooldowns.
 *
 * At NONE the pipelines run at their configured maximum (OCR uses up to two
 * sessions). As the platform reports thermal pressure we stop adding heat:
 * one worker plus a growing cooldown between photos, and a full pause at
 * CRITICAL or above until the device cools back down. A fixed tiny delay at
 * full concurrency barely changes sustained CPU load; reacting to the real
 * thermal status is both cooler when hot and fast when cool.
 */
object ThermalPolicy {
    fun budget(status: Int, maxWorkers: Int): ThermalBudget {
        val requested = maxWorkers.coerceAtLeast(1)
        return when {
            status >= ThermalLevel.CRITICAL -> ThermalBudget(maxWorkers = 0, pauseBetweenMs = 0L)
            status >= ThermalLevel.SEVERE -> ThermalBudget(maxWorkers = 1, pauseBetweenMs = 1_500L)
            status >= ThermalLevel.MODERATE -> ThermalBudget(maxWorkers = 1, pauseBetweenMs = 400L)
            status >= ThermalLevel.LIGHT -> ThermalBudget(maxWorkers = 1, pauseBetweenMs = 100L)
            else -> ThermalBudget(maxWorkers = requested, pauseBetweenMs = 0L)
        }
    }

    /**
     * Budget for wide throughput batches whose workers are single-threaded
     * calls sharing one model session (semantic indexing). Dropping such a
     * batch to one worker at LIGHT would be slower than the old sequential
     * loop, so LIGHT halves the pool and MODERATE keeps two workers with a
     * short cooldown; SEVERE and CRITICAL fall back to the single-worker
     * cooldown / full pause of [budget].
     */
    fun batchBudget(status: Int, maxWorkers: Int): ThermalBudget {
        val requested = maxWorkers.coerceAtLeast(1)
        return when {
            status >= ThermalLevel.CRITICAL -> ThermalBudget(maxWorkers = 0, pauseBetweenMs = 0L)
            status >= ThermalLevel.SEVERE -> ThermalBudget(maxWorkers = 1, pauseBetweenMs = 1_500L)
            status >= ThermalLevel.MODERATE -> ThermalBudget(
                maxWorkers = (requested / 4).coerceIn(1, 2),
                pauseBetweenMs = 250L,
            )
            status >= ThermalLevel.LIGHT -> ThermalBudget(
                maxWorkers = (requested / 2).coerceIn(1, 4),
                pauseBetweenMs = 0L,
            )
            else -> ThermalBudget(maxWorkers = requested, pauseBetweenMs = 0L)
        }
    }
}

/**
 * Paces long CPU/native batches from the device thermal status. Workers call
 * [ready] before reserving an item (waiting out critical heat and retiring
 * surplus workers when the allowed concurrency drops) and [coolDown] between
 * items. All waits are suspending and poll on cancellation, so Stop remains
 * responsive even while a hot device is paused.
 */
class ThermalGovernor(
    private val status: () -> Int,
    private val pollIntervalMs: Long = DEFAULT_POLL_MS,
    private val policy: (status: Int, maxWorkers: Int) -> ThermalBudget = ThermalPolicy::budget,
) {
    fun currentStatus(): Int = status()

    fun budget(maxWorkers: Int): ThermalBudget = policy(status(), maxWorkers)

    /** Same status source and polling, with a different throttling policy. */
    fun withPolicy(policy: (status: Int, maxWorkers: Int) -> ThermalBudget): ThermalGovernor =
        ThermalGovernor(status, pollIntervalMs, policy)

    /**
     * Returns false when cancelled or when this worker should retire for the
     * rest of the pass because the thermal budget allows fewer workers.
     * While work is paused at critical heat, waits for the status to drop.
     */
    suspend fun ready(
        worker: Int,
        maxWorkers: Int,
        isCancelled: () -> Boolean,
        onWait: () -> Unit = {},
    ): Boolean {
        while (true) {
            if (isCancelled()) return false
            val budget = budget(maxWorkers)
            if (!budget.paused) return worker < budget.maxWorkers
            onWait()
            delay(pollIntervalMs)
        }
    }

    /**
     * Like [ready], but a surplus worker waits for thermal capacity to return
     * instead of retiring from the pass. Wide indexing pools use this so a
     * temporary LIGHT/MODERATE signal trims concurrency without permanently
     * losing workers after the device cools.
     */
    suspend fun awaitTurn(
        worker: Int,
        maxWorkers: Int,
        isCancelled: () -> Boolean,
        onWait: () -> Unit = {},
    ): Boolean {
        while (true) {
            if (isCancelled()) return false
            val budget = budget(maxWorkers)
            if (budget.paused) {
                onWait()
                delay(pollIntervalMs)
                continue
            }
            if (worker < budget.maxWorkers) return true
            onWait()
            delay(pollIntervalMs)
        }
    }

    /**
     * Applies the current inter-item cooldown. [processedAny] must be false
     * before the worker's first item so a cold batch starts immediately and
     * never pays a trailing cooldown after the final item. If critical heat
     * is reached during the cooldown, waits until it clears before returning
     * true.
     */
    suspend fun coolDown(
        processedAny: Boolean,
        maxWorkers: Int,
        isCancelled: () -> Boolean,
        onWait: () -> Unit = {},
    ): Boolean {
        if (!processedAny) return !isCancelled()
        if (isCancelled()) return false
        val first = budget(maxWorkers)
        if (!first.paused && first.pauseBetweenMs > 0) {
            onWait()
            delay(first.pauseBetweenMs)
        }
        while (true) {
            if (isCancelled()) return false
            if (!budget(maxWorkers).paused) return true
            onWait()
            delay(pollIntervalMs)
        }
    }

    companion object {
        const val DEFAULT_POLL_MS = 2_000L

        fun unlimited(): ThermalGovernor = ThermalGovernor({ ThermalLevel.NONE })
    }
}
