package com.pocketgallery.ui.gallery

import kotlin.math.roundToInt

/**
 * Fast-scroll thumb math for the gallery grid.
 *
 * The thumb maps a 0..1 lane position onto the grid's item index (the lazy
 * grid counts month/year headers as items). Pure so the jump behaviour is
 * unit-tested without Compose.
 */
object FastScroll {

    /** How long the thumb stays visible after the last scroll/drag event. */
    const val VISIBLE_MS = 1_500L

    /** Lane position → nearest grid item index (clamped). */
    fun itemForFraction(fraction: Float, itemCount: Int): Int {
        if (itemCount <= 1) return 0
        val f = fraction.coerceIn(0f, 1f)
        return (f * (itemCount - 1)).roundToInt()
    }

    /** Grid item index → lane position (clamped). */
    fun fractionForItem(index: Int, itemCount: Int): Float {
        if (itemCount <= 1) return 0f
        return index.coerceIn(0, itemCount - 1).toFloat() / (itemCount - 1)
    }
}
