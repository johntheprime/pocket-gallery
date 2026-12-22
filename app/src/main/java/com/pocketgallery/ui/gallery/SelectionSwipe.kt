package com.pocketgallery.ui.gallery

/**
 * Square-selection drag math, kept free of Compose types so it can be tested
 * on the JVM. The UI maps `LazyGridItemInfo` to [Cell] and feeds pointer
 * positions here.
 */
object SelectionSwipe {

    data class Cell(
        /** Grid item index (headers included). */
        val index: Int,
        val photoId: Long,
        val top: Int,
        val left: Int,
        val bottom: Int,
        val right: Int,
    )

    /** Photo cell under a pointer position, or null over a header/gap. */
    fun cellAt(cells: List<Cell>, x: Float, y: Float): Cell? = cells.firstOrNull {
        x >= it.left && x < it.right && y >= it.top && y < it.bottom
    }

    /**
     * Cell a long press actually started on. `detectDragGesturesAfterLongPress`
     * reports the pointer position when the long-press timer fires, not the
     * original down — a finger often settles a few pixels during those ~500 ms.
     * Near a cell's bottom edge that drift crosses into the row below, so the
     * photo *under* the finger was selected instead of the one it pressed.
     * Prefer the recorded down position when it still lands on a photo.
     */
    fun startCell(
        cells: List<Cell>,
        downX: Float,
        downY: Float,
        dragX: Float,
        dragY: Float,
    ): Cell? = cellAt(cells, downX, downY) ?: cellAt(cells, dragX, dragY)

    /**
     * Cell used while swiping. The first move events after a long press still
     * carry the same settling drift as `startCell`; without a tolerance they
     * select the row below immediately after the correct photo was painted.
     * Stay on the start cell until the finger has moved more than [slopPx],
     * then follow the pointer normally.
     */
    fun cellAfterDrift(
        cells: List<Cell>,
        start: Cell,
        downX: Float,
        downY: Float,
        x: Float,
        y: Float,
        slopPx: Float,
    ): Cell {
        val dx = x - downX
        val dy = y - downY
        return if (dx * dx + dy * dy <= slopPx * slopPx) {
            start
        } else {
            cellAt(cells, x, y) ?: start
        }
    }

    /** Inclusive index span, regardless of drag direction. */
    fun span(from: Int, to: Int): IntRange = if (from <= to) from..to else to..from

    /**
     * Whether a swipe that starts on [id] adds (returns true) or removes
     * photos. Starting on an unselected photo selects; starting on a selected
     * one deselects, so the same gesture works in both directions.
     */
    fun selectMode(selection: Set<Long>, id: Long): Boolean = id !in selection

    /** Select-all/deselect-all toggle for a month or year group. */
    fun toggledGroup(selection: Set<Long>, ids: List<Long>): Set<Long> {
        if (ids.isEmpty()) return selection
        return if (ids.all { it in selection }) selection - ids.toSet() else selection + ids.toSet()
    }

    /** Photo ids whose grid items fall between two touched indices. */
    fun idsInSpan(cells: List<Cell>, fromIndex: Int, toIndex: Int): List<Long> {
        val range = span(fromIndex, toIndex)
        return cells.filter { it.index in range }.map { it.photoId }.distinct()
    }
}
