package com.pocketgallery.data.settings

/**
 * Global grid density. One tap ("zoom out") walks the ladder and wraps:
 * 3 → 4 → 8 → 16 → 3. Values outside the ladder are treated as the default.
 */
object GridDensity {

    val LEVELS = listOf(3, 4, 8, 16)

    fun sanitize(columns: Int): Int = if (columns in LEVELS) columns else LEVELS.first()

    /**
     * One step towards more columns (pinch out / zoom out):
     * 3 → 4 → 8 → 16, then clamped at 16. Never wraps around.
     */
    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1).coerceAtMost(LEVELS.lastIndex)]
    }

    /**
     * One step towards fewer columns (pinch in / zoom in):
     * 16 → 8 → 4 → 3, then clamped at 3. Never wraps around.
     */
    fun previous(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index - 1).coerceAtLeast(0)]
    }
}
