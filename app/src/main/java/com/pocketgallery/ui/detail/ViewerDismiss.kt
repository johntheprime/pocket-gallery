package com.pocketgallery.ui.detail

/**
 * Pull-down-to-dismiss policy for the full-screen viewer. Pure so the
 * threshold behaviour is unit-testable; the composable supplies pixels.
 */
object ViewerDismiss {

    /** Drag distance (dp) that commits the dismiss on release. */
    const val THRESHOLD_DP = 88f

    /** Fraction of the drag applied as a visual offset while pulling. */
    const val OFFSET_FACTOR = 0.45f

    /** True when the released drag is long enough to leave the viewer. */
    fun shouldDismiss(pullPx: Float, thresholdPx: Float): Boolean =
        thresholdPx > 0f && pullPx >= thresholdPx

    /** Visual progress 0..1 for fading the photo while pulling. */
    fun progress(pullPx: Float, thresholdPx: Float): Float =
        if (thresholdPx <= 0f) 0f else (pullPx / thresholdPx).coerceIn(0f, 1f)
}
