package com.pocketgallery.ui.detail

/** Destination label for a one-tap exit from nested viewer flows. */
enum class ExitAction { EXIT_SEARCH, BACK_TO_GALLERY }

/** What the bottom Link button does in a search or similar result viewer. */
enum class LinkAction { OPEN_ORIGINAL, ENTER_NEIGHBORS, EXIT_NEIGHBORS }


/** Pan/zoom transform of one image pane in comparison view. */
data class PaneTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

/** Pure visibility and label rules for viewer chrome buttons. */
object ViewerControls {

    /**
     * One-tap exit chip in the viewer top bar. Never shown on an opened similar
     * photo or on the linked original/neighbor photo view: Back (and the bottom
     * Link button) pops one hop back along the hyperlink trail instead of
     * throwing the user straight out to the gallery.
     */
    fun showExitAll(
        trailDepth: Int,
        similarMode: Boolean,
        similarGrid: Boolean,
        neighborsMode: Boolean,
    ): Boolean = trailDepth > 0 && !neighborsMode && !(similarMode && !similarGrid)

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

    /**
     * In search result and similar result viewers (plus the linked neighbors /
     * original view they jump to), the bottom secondary slot is Link rather
     * than Compress: compressing individual search hits mid-flow is not needed.
     * Plain gallery photos keep Compress/Restore.
     */
    fun useLinkSecondaryAction(
        fromSearch: Boolean,
        similarMode: Boolean,
        neighborsMode: Boolean,
    ): Boolean = fromSearch || similarMode || neighborsMode

    /**
     * Hyperlink target of the bottom Link button: on a similar result it jumps
     * to the original source photo; on a text-search hit it links gallery
     * neighbor photos around that hit; when already browsing that linked
     * neighborhood/original view it returns to the previous result list.
     */
    fun linkAction(neighborsMode: Boolean, similarMode: Boolean): LinkAction = when {
        neighborsMode -> LinkAction.EXIT_NEIGHBORS
        similarMode -> LinkAction.OPEN_ORIGINAL
        else -> LinkAction.ENTER_NEIGHBORS
    }

    /**
     * Link is only available when comparison is not active, and link-to-original
     * needs a known source photo.
     */
    fun linkEnabled(
        compareActive: Boolean,
        action: LinkAction,
        hasSource: Boolean,
    ): Boolean = !compareActive && (action != LinkAction.OPEN_ORIGINAL || hasSource)

    /**
     * Optional filename badge on an opened search/similarity result photo.
     * Uses explicit origin (fromSearch / similarMode / linked neighbors) rather
     * than highlightQuery, which is null when Find similar started from gallery.
     */
    fun showFileNameBadge(
        enabled: Boolean,
        hasPhoto: Boolean,
        compareActive: Boolean,
        fromSearch: Boolean,
        similarMode: Boolean,
        neighborsMode: Boolean,
    ): Boolean = enabled && hasPhoto && !compareActive &&
        (fromSearch || similarMode || neighborsMode)

    /**
     * Transform for a pointer event inside a compare pane, and whether the pane
     * should consume the pointer's position changes.
     *
     * At 1x zoom with a single finger we return consume=false so the enclosing
     * HorizontalPager receives the horizontal swipe to page results. Two-finger
     * pinches (>= 2 pointers) zoom, and once zoomed in single-finger drags pan
     * the image instead of changing pages.
     */
    fun paneTransform(
        current: PaneTransform,
        panX: Float,
        panY: Float,
        zoom: Float,
        pointerCount: Int,
    ): Pair<PaneTransform, Boolean> {
        val canInteract = pointerCount >= 2 || current.scale > 1.01f
        if (!canInteract) return current to false
        val nextScale = (current.scale * zoom).coerceIn(1f, 6f)
        if (nextScale <= 1.01f) {
            return PaneTransform(1f, 0f, 0f) to true
        }
        return PaneTransform(
            scale = nextScale,
            offsetX = current.offsetX + panX,
            offsetY = current.offsetY + panY,
        ) to true
    }
}
