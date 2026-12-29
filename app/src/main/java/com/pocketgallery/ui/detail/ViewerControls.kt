package com.pocketgallery.ui.detail

/** Destination label for a one-tap exit from nested viewer flows. */
enum class ExitAction { EXIT_SEARCH, BACK_TO_GALLERY }

/** Pure visibility and label rules for viewer chrome buttons. */
object ViewerControls {

    /**
     * The Link button swaps a filtered/subset pager (search results) to adjacent
     * full-gallery photos, or exits neighbors mode back to results. Hidden in
     * the similar-photo detail view so the top bar stays minimal.
     */
    fun showNeighborsLink(
        highlightQuery: String?,
        neighborsMode: Boolean,
        similarMode: Boolean,
    ): Boolean = neighborsMode || (!similarMode && !highlightQuery.isNullOrBlank())

    /**
     * The one-tap exit shortcut never appears inside the similar-photo detail
     * viewer (Back returns to the similar grid, where the exit button lives).
     */
    fun showExitAll(trailDepth: Int, similarMode: Boolean, similarGrid: Boolean): Boolean =
        trailDepth > 0 && !(similarMode && !similarGrid)

    /**
     * One-tap exit labels never say "Exit viewer": search-origin flows exit the
     * search, gallery-origin flows return to the gallery.
     */
    fun exitAction(fromSearch: Boolean): ExitAction =
        if (fromSearch) ExitAction.EXIT_SEARCH else ExitAction.BACK_TO_GALLERY

    /**
     * The bottom Compare action is shown on an opened similar photo while the
     * source photo is known; it toggles inline comparison in place.
     */
    fun showCompareAction(similarMode: Boolean, similarGrid: Boolean, hasSource: Boolean): Boolean =
        similarMode && !similarGrid && hasSource

    /** Compare view puts original and result side by side in landscape. */
    fun compareSideBySide(maxWidthPx: Int, maxHeightPx: Int): Boolean =
        maxWidthPx > maxHeightPx
}
