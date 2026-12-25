package com.pocketgallery.ocr

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tracks active OCR jobs so the foreground Activity can keep the screen on
 * while OCR runs. Ref-counted so overlapping OCR jobs never release each
 * other's handle.
 *
 * Window dimming after [DIM_AFTER_MS] of user inactivity is handled by
 * [OcrScreenDimController] in MainActivity. This object deliberately holds
 * no display wake lock: OCR CPU time is kept alive by WorkManager's wake lock.
 */
object OcrScreenKeeper {

    const val DIM_AFTER_MS = 5 * 60 * 1_000L
    const val DIM_BRIGHTNESS = 0.01f

    private val refs = AtomicInteger(0)
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> get() = _active

    /** Acquire for the duration of one OCR job; close the returned handle in finally. */
    fun acquire(): AutoCloseable {
        if (refs.incrementAndGet() == 1) {
            _active.value = true
        }
        return AutoCloseable { release() }
    }

    fun release() {
        if (refs.get() <= 0) return
        if (refs.decrementAndGet() == 0) {
            _active.value = false
        }
    }

    /** Clear state after a killed worker / stale recovery. */
    fun reset() {
        refs.set(0)
        _active.value = false
    }
}
