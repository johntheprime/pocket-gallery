package com.pocketgallery.ocr

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tracks active OCR jobs so the foreground Activity can keep the screen awake
 * for at most [DIM_AFTER_MS], then permanently dim the window and stop pinning
 * the display. Ref-counted so overlapping OCR jobs never release each other's
 * handle and the dim deadline is measured from the first job's start.
 *
 * This deliberately holds no display wake lock: a background OCR pass must
 * never force the screen to stay on. WorkManager already keeps the CPU awake
 * for the worker, so OCR continues with the display off or the app backgrounded.
 */
object OcrScreenKeeper {

    const val DIM_AFTER_MS = 5 * 60 * 1_000L
    const val DIM_BRIGHTNESS = 0.01f

    private val refs = AtomicInteger(0)
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> get() = _active

    /** Elapsed-real-time start of the current OCR streak; 0 when idle. */
    @Volatile
    private var startedAtMs: Long = 0L

    /** Acquire for the duration of one OCR job; close the returned handle in finally. */
    fun acquire(): AutoCloseable {
        if (refs.incrementAndGet() == 1) {
            startedAtMs = SystemClock.elapsedRealtime()
            _active.value = true
        }
        return AutoCloseable { release() }
    }

    fun release() {
        if (refs.get() <= 0) return
        if (refs.decrementAndGet() == 0) {
            _active.value = false
            startedAtMs = 0L
        }
    }

    /** Milliseconds left before the still-active OCR streak must dim; 0 when due. */
    fun remainingBeforeDimMs(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        if (refs.get() <= 0) return DIM_AFTER_MS
        return ocrDimRemainingMs(startedAtMs, nowMs)
    }

    /** Clear state after a killed worker / stale recovery. */
    fun reset() {
        refs.set(0)
        _active.value = false
        startedAtMs = 0L
    }
}

/** Remaining keep-awake budget for an OCR streak that started at [startedAtMs]. */
internal fun ocrDimRemainingMs(startedAtMs: Long, nowMs: Long): Long =
    (startedAtMs + OcrScreenKeeper.DIM_AFTER_MS - nowMs).coerceAtLeast(0L)
