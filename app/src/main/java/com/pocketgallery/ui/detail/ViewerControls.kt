package com.pocketgallery.ui.detail

/** Destination label for a one-tap exit from nested viewer flows. */
enum class ExitAction { EXIT_SEARCH, BACK_TO_GALLERY }

/** What the bottom Link button does in a search or similar result viewer. */
enum class LinkAction { ENTER_NEIGHBORS, EXIT_NEIGHBORS }


/** Pan/zoom transform of one image pane in comparison view. */
data class PaneTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
)

/** ContentScale.Fit rect of the base image inside the overlay compare pane (px). */
data class OverlayFitRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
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
     * Compare pager chevrons are chrome, not content: they appear while the
     * pager is being scrolled (or right after a page change) and fade out once
     * the user goes idle, so swiping stays the primary navigation.
     */
    const val COMPARE_ORBS_HIDE_DELAY_MS = 1400L

    fun compareOrbsVisible(
        scrolling: Boolean,
        idleMs: Long,
        hideDelayMs: Long = COMPARE_ORBS_HIDE_DELAY_MS,
    ): Boolean = scrolling || idleMs < hideDelayMs

    /**
     * Displayed rect (px) of an image laid out with ContentScale.Fit inside a
     * box of [boxWidth] x [boxHeight] pixels — the rect the overlay compare
     * must fill so both photos map pixel onto pixel. Null for degenerate input.
     */
    fun overlayFitRect(
        boxWidth: Float,
        boxHeight: Float,
        imageWidth: Int,
        imageHeight: Int,
    ): OverlayFitRect? {
        if (boxWidth <= 0f || boxHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) return null
        val scale = minOf(boxWidth / imageWidth, boxHeight / imageHeight)
        val w = imageWidth * scale
        val h = imageHeight * scale
        return OverlayFitRect((boxWidth - w) / 2f, (boxHeight - h) / 2f, w, h)
    }

    /**
     * Transform for the overlay compare's top layer. Unlike [paneTransform]
     * there is no pager underneath, so a single-finger drag always pans (that
     * is how the user aligns the two photos pixel by pixel); pinch zooms and
     * the gesture is always consumed.
     */
    fun overlayTransform(
        current: PaneTransform,
        panX: Float,
        panY: Float,
        zoom: Float,
    ): Pair<PaneTransform, Boolean> {
        val scale = (current.scale * zoom).coerceIn(1f, 6f)
        return PaneTransform(scale, current.offsetX + panX, current.offsetY + panY) to true
    }

    /**
     * Transform for the whole overlay compare stack (F114): two-finger pinch
     * or drag resizes/pans BOTH photos together so they stay pixel-aligned
     * while zooming into details. Zoom is anchored at the gesture centroid
     * (the point under the fingers stays put) and pan follows the fingers
     * scaled by the current zoom because pointer deltas arrive in the
     * stack's pre-scale local coordinates. Single-finger input at 1x is left
     * unconsumed — the top layer owns it for alignment; once zoomed in, a
     * single finger pans the stack from areas the top layer does not cover.
     */
    fun overlayStackTransform(
        current: PaneTransform,
        panX: Float,
        panY: Float,
        zoom: Float,
        pointerCount: Int,
        focusX: Float,
        focusY: Float,
        centerX: Float,
        centerY: Float,
    ): Pair<PaneTransform, Boolean> {
        val canInteract = pointerCount >= 2 || current.scale > 1.01f
        if (!canInteract) return current to false
        val nextScale = (current.scale * zoom).coerceIn(1f, 6f)
        val nextX = current.offsetX -
            (focusX - centerX) * (nextScale - current.scale) +
            panX * current.scale
        val nextY = current.offsetY -
            (focusY - centerY) * (nextScale - current.scale) +
            panY * current.scale
        return PaneTransform(nextScale, nextX, nextY) to true
    }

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
     * Hyperlink target of the bottom Link button: on a result photo (search hit
     * or similar match) it links that same current photo into its position in
     * the whole gallery; when already browsing that linked neighborhood view
     * it returns to the previous result list. To open the similarity source
     * original itself, use the source card on the Similar photos grid.
     */
    fun linkAction(neighborsMode: Boolean): LinkAction =
        if (neighborsMode) LinkAction.EXIT_NEIGHBORS else LinkAction.ENTER_NEIGHBORS

    /** Link is only available when comparison is not active. */
    fun linkEnabled(compareActive: Boolean): Boolean = !compareActive

    /**
     * Rectangular area search is offered on ordinary photos in the viewer
     * (including search hits and linked neighbors), never on videos or while
     * already browsing a similar set.
     */
    fun showAreaSearchAction(
        similarMode: Boolean,
        isVideo: Boolean,
        regionSelecting: Boolean,
    ): Boolean = !similarMode && !isVideo && !regionSelecting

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
