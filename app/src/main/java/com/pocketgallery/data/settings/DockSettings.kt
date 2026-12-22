package com.pocketgallery.data.settings

/** What each floating-dock tab shows: symbol + text (default), symbol, or text. */
enum class DockItemStyle(val key: String) {
    ICON_AND_LABEL("icon_label"),
    ICON_ONLY("icon"),
    LABEL_ONLY("label"),
    ;

    companion object {
        fun fromKey(key: String?): DockItemStyle =
            entries.firstOrNull { it.key == key } ?: ICON_AND_LABEL
    }
}

/** Floating-dock appearance: translucency degree and item presentation. */
data class DockSettings(
    /** 0 = solid, 100 = fully clear; 50 is the balanced glass default. */
    val transparencyPercent: Int = DEFAULT_TRANSPARENCY,
    val itemStyle: DockItemStyle = DockItemStyle.ICON_AND_LABEL,
) {
    companion object {
        const val DEFAULT_TRANSPARENCY = 50
        const val MIN_TRANSPARENCY = 0
        const val MAX_TRANSPARENCY = 100

        fun sanitizeTransparency(percent: Int): Int =
            percent.coerceIn(MIN_TRANSPARENCY, MAX_TRANSPARENCY)

        /** Base opacity: 0% transparency → 1.0, 100% → 0.0. */
        fun glassAlpha(percent: Int): Float =
            1f - sanitizeTransparency(percent) / 100f

        /**
         * Top of the vertical glass gradient. At the 50% default this is
         * 0.62 (and [glassBottomAlpha] is 0.48), matching the earlier dark
         * dock and averaging slightly more solid than a raw 50/50 blend so
         * labels stay readable.
         */
        fun glassTopAlpha(percent: Int): Float =
            (glassAlpha(percent) * 1.24f).coerceIn(0f, 1f)

        /** Bottom of the vertical glass gradient; slightly more see-through. */
        fun glassBottomAlpha(percent: Int): Float =
            (glassAlpha(percent) * 0.96f).coerceIn(0f, 1f)
    }
}
