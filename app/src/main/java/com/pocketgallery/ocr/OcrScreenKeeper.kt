package com.pocketgallery.ocr

import android.content.Context
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the screen awake while OCR is running and exposes that state to the
 * Activity, which dims the window after [DIM_AFTER_MS] to avoid a static bright
 * display burning in during a long batch. Ref-counted so overlapping OCR jobs
 * never release each other's wake lock.
 */
object OcrScreenKeeper {

    const val DIM_AFTER_MS = 5 * 60 * 1_000L
    const val DIM_BRIGHTNESS = 0.12f

    private val refs = AtomicInteger(0)
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> get() = _active

    private var wakeLock: PowerManager.WakeLock? = null

    /** Acquire for the duration of one OCR job; close the returned handle in finally. */
    @Suppress("DEPRECATION")
    fun acquire(context: Context): AutoCloseable {
        if (refs.incrementAndGet() == 1) {
            runCatching {
                val pm = context.applicationContext
                    .getSystemService(Context.POWER_SERVICE) as? PowerManager
                val lock = pm?.newWakeLock(
                    PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE,
                    "pocketgallery:ocr",
                )
                lock?.setReferenceCounted(false)
                lock?.acquire()
                wakeLock = lock
            }
            _active.value = true
        }
        return AutoCloseable { release() }
    }

    fun release() {
        if (refs.get() <= 0) return
        if (refs.decrementAndGet() == 0) {
            _active.value = false
            runCatching { wakeLock?.release() }
            wakeLock = null
        }
    }

    /** Clear state after a killed worker / stale recovery. */
    fun reset() {
        refs.set(0)
        _active.value = false
        runCatching { wakeLock?.release() }
        wakeLock = null
    }
}
