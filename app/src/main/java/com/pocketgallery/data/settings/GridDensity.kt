package com.pocketgallery.data.settings

/**
 * Global grid density. One tap ("zoom out") walks the ladder and wraps:
 * 3 → 4 → 8 → 16 → 3. Values outside the ladder are treated as the default.
 */
object GridDensity {

    val LEVELS = listOf(3, 4, 8, 16)

    fun sanitize(columns: Int): Int = if (columns in LEVELS) columns else LEVELS.first()

    fun next(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index + 1) % LEVELS.size]
    }

    /** Opposite direction (pinch-in): 16 → 8 → 4 → 3 → 16. */
    fun previous(current: Int): Int {
        val index = LEVELS.indexOf(sanitize(current))
        return LEVELS[(index - 1 + LEVELS.size) % LEVELS.size]
    }
}
