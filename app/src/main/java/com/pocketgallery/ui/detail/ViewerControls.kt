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
}
