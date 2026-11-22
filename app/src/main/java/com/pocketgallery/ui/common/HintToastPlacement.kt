package com.pocketgallery.ui.common

import kotlin.math.roundToInt

/**
 * Long-press hints use a text Toast, which Android always draws near the
 * bottom by default — exactly where the app's floating tab dock sits. Place
 * them near the top instead so the dock cannot cover the hint.
 */
internal object HintToastPlacement {
    const val TOP_OFFSET_DP = 72

    /** Top gravity offset in pixels for the supplied display density. */
    fun topOffsetPx(density: Float): Int = (TOP_OFFSET_DP * density).roundToInt()
}
