package com.pocketgallery.ocr

import android.os.SystemClock

/**
 * State machine for foreground OCR screen handling:
 * - `FLAG_KEEP_SCREEN_ON` stays set for the entire OCR pass (never released at dim).
 * - The window dims only after [dimAfterMs] of user inactivity (not OCR start).
 * - Any touch or key interaction immediately clears dimming and restarts the
 *   [dimAfterMs] inactivity countdown.
 * - Pausing the Activity or ending OCR deactivates it, cancels dimming, and
 *   restores normal brightness.
 */
internal class OcrScreenDimController(
    private val dimAfterMs: Long = OcrScreenKeeper.DIM_AFTER_MS,
    private val nowMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    var isDimmed: Boolean = false
        private set

    private var active = false
    private var lastInteractionMs = 0L

    /** True while OCR is active and the window should pin the screen awake. */
    val keepScreenOn: Boolean get() = active

    /**
     * Activate/deactivate OCR screen handling (OCR started/stopped, or Activity
     * resumed/paused). Activating brightens and starts a fresh inactivity window
     * so a returning user never lands on an already-dim screen.
     *
     * Returns delay in ms until the dim timer should fire, or null to cancel it.
     */
    fun setActive(active: Boolean): Long? {
        this.active = active
        isDimmed = false
        if (!active) return null
        lastInteractionMs = nowMs()
        return dimAfterMs
    }

    /**
     * User touched the screen or pressed a key: un-dim and restart the inactivity
     * countdown. Returns delay in ms until the next dim, or null when inactive.
     */
    fun onUserInteraction(): Long? {
        if (!active) return null
        isDimmed = false
        lastInteractionMs = nowMs()
        return dimAfterMs
    }

    /**
     * Dim timer fired. Returns true only if the window should dim now (still
     * active and no interaction within the last [dimAfterMs]). False means the
     * timer was stale: caller should stay bright and re-arm if still active.
     */
    fun onDimTimer(): Boolean {
        if (!active) return false
        if (remainingBeforeDimMs() > 0L) return false
        isDimmed = true
        return true
    }

    fun remainingBeforeDimMs(): Long {
        if (!active) return dimAfterMs
        return (lastInteractionMs + dimAfterMs - nowMs()).coerceAtLeast(0L)
    }
}
