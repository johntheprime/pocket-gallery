package com.pocketgallery.ui.detail

/** Pure visibility rules for viewer chrome buttons. */
object ViewerControls {

    /**
     * The Link button swaps a filtered/subset pager (search or similar results)
     * to adjacent full-gallery photos, or exits neighbors mode back to results.
     * When the viewer was opened directly from the gallery, its pager already
     * contains the adjacent photos, so the button is redundant.
     */
    fun showNeighborsLink(
        highlightQuery: String?,
        neighborsMode: Boolean,
        similarMode: Boolean,
    ): Boolean = !highlightQuery.isNullOrBlank() || neighborsMode || similarMode

    /**
     * The one-tap "exit all" shortcut appears only once the roaming trail has
     * at least one step, so a single back still pops one level and deep nests
     * can be left in one tap.
     */
    fun showExitAll(trailDepth: Int): Boolean = trailDepth > 0

    /**
     * The "Original" shortcut is for an opened similar photo (not the grouped
     * grid, which already shows the source photo on top) while the source
     * photo is known.
     */
    fun showOriginalShortcut(similarMode: Boolean, similarGrid: Boolean, hasSource: Boolean): Boolean =
        similarMode && !similarGrid && hasSource
}
