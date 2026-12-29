package com.pocketgallery.data.settings

/**
 * Advanced search-result filename overlay: off by default, with adjustable
 * text size and color. Applied on top of search result thumbnails and on the
 * individually opened photo when it was opened from search results.
 */
data class SearchFileNameDisplay(
    val enabled: Boolean = false,
    val sizeSp: Int = DEFAULT_SIZE_SP,
    val colorArgb: Long = DEFAULT_COLOR_ARGB,
) {
    companion object {
        const val DEFAULT_SIZE_SP = 12
        const val MIN_SIZE_SP = 8
        const val MAX_SIZE_SP = 24
        const val DEFAULT_COLOR_ARGB = 0xFFFFFFFFL

        /** Preset swatches offered in Settings → Advanced. */
        val COLOR_PRESETS: List<Long> = listOf(
            0xFFFFFFFFL, // white
            0xFF000000L, // black
            0xFFFFD54FL, // yellow
            0xFF69F0AEL, // mint
            0xFF82B1FFL, // light blue
            0xFFFFB74DL, // orange
            0xFFFF80ABL, // pink
            0xFFE0E0E0L, // light grey
        )

        fun sanitizeSize(sizeSp: Int): Int = sizeSp.coerceIn(MIN_SIZE_SP, MAX_SIZE_SP)

        /** Filename colors are always opaque so text stays legible over photos. */
        fun sanitizeColor(argb: Long): Long = (argb and 0x00FFFFFFL) or 0xFF000000L
    }
}
