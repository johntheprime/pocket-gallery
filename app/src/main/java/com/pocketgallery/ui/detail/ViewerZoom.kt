package com.pocketgallery.ui.detail

/** Pure scale policy for the photo viewer. */
object ViewerZoom {

    const val MIN = 1f
    const val MAX = 5f
    const val DOUBLE_TAP = 2.5f

    fun clamp(scale: Float): Float = scale.coerceIn(MIN, MAX)

    /** Double-tap: zoom in from 1×, otherwise reset to fit. */
    fun nextDoubleTap(current: Float): Float =
        if (current > 1.01f) MIN else DOUBLE_TAP
}
