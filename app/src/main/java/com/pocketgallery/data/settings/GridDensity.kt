package com.pocketgallery.data.settings

/**
 * Global grid density. Ladder: 3 → 4 → 8, clamped at 8 columns so a row
 * never shows more than 8 photos and dense grids stay smooth while scrolling.
 * Legacy or unknown stored values fall back to the nearest allowed density.
 */
object GridDensity {

    val LEVELS = listOf(3, 4, 8)

    fun sanitize(columns: Int): Int = when {
        columns in LEVELS -> columns
        columns > LEVELS.last() -> LEVELS.last()
        else -> LEVELS.first()
    }

    /**
     * One step towards more columns (pinch out / zoom out):
     * 3 → 4 → 8, then clamped at 8. Never wraps around.
     */
    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1).coerceAtMost(LEVELS.lastIndex)]
    }

    /**
     * One step towards fewer columns (pinch in / zoom in):
     * 8 → 4 → 3, then clamped at 3. Never wraps around.
     */
    fun previous(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index - 1).coerceAtLeast(0)]
    }
}
