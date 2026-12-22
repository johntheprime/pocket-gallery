package com.pocketgallery.ui.gallery

/**
 * One pointer-layer selection state machine for the photo grid.
 *
 * States: IDLE → PRESSED (finger down on a cell) → either
 *  - SCROLLING: moved past touch slop before the long-press timeout; the
 *    gesture is no longer ours and can never select anything, or
 *  - PAINTING: stationary long press; selects (or deselects) the down cell and
 *    paints across the span while dragging, or
 *  - Tap: released while still within slop and before the timeout.
 *
 * Keeping this pure makes the gesture contract unit-testable and removes the
 * temporal "swallow the next tap for 250 ms" hack: a paint gesture's release
 * is consumed by the same state machine and can never be dispatched as a tap.
 */
class SelectionGesture(private val touchSlopPx: Float) {

    enum class State { IDLE, PRESSED, PAINTING, SCROLLING }

    sealed interface Event {
        /** A short tap on [photoId] (null when down landed on a header/gap). */
        data class Tap(val photoId: Long?) : Event

        /** Select ([add] = true) or deselect these photo ids. */
        data class Paint(val ids: List<Long>, val add: Boolean) : Event
    }

    var state: State = State.IDLE
        private set

    private var downX = 0f
    private var downY = 0f
    private var downCell: SelectionSwipe.Cell? = null
    private var paintAdd = false
    private var lastPaintIndex = -1

    /**
     * New gesture; [cells] are the visible photo cells at down time.
     *
     * [paintImmediately] is used in explicit selection mode: touching a photo
     * starts painting at once (select or deselect the touched cell), so batch
     * selection is a simple swipe and a tap is a simple pick — no long press.
     * A down over a header/gap still stays PRESSED so the grid can scroll or
     * the header can toggle its group. Returns the initial paint event when
     * painting started immediately.
     */
    fun onDown(
        x: Float,
        y: Float,
        cells: List<SelectionSwipe.Cell>,
        paintImmediately: Boolean = false,
        selection: Set<Long> = emptySet(),
    ): Event.Paint? {
        downX = x
        downY = y
        downCell = SelectionSwipe.cellAt(cells, x, y)
        paintAdd = false
        lastPaintIndex = -1
        if (paintImmediately) {
            val cell = downCell
            if (cell != null) {
                paintAdd = SelectionSwipe.selectMode(selection, cell.photoId)
                lastPaintIndex = cell.index
                state = State.PAINTING
                return Event.Paint(listOf(cell.photoId), paintAdd)
            }
        }
        state = State.PRESSED
        return null
    }

    /** Returns true when the pointer left the touch slop and became a scroll. */
    fun onMove(x: Float, y: Float): Boolean {
        if (state != State.PRESSED) return false
        return if (distance(x, y) > touchSlopPx) {
            state = State.SCROLLING
            true
        } else {
            false
        }
    }

    /**
     * Long-press timeout elapsed while still pressed. Returns the initial
     * paint selection, or null when the down landed on a header/gap or the
     * gesture already became a scroll.
     */
    fun onLongPress(selection: Set<Long>): Event.Paint? {
        if (state != State.PRESSED) return null
        val cell = downCell ?: run {
            state = State.SCROLLING
            return null
        }
        paintAdd = SelectionSwipe.selectMode(selection, cell.photoId)
        lastPaintIndex = cell.index
        state = State.PAINTING
        return Event.Paint(listOf(cell.photoId), paintAdd)
    }

    /**
     * Drag while painting: returns the ids in the span between the last
     * painted index and the cell under the pointer. Drift within slop stays on
     * the start cell. Null when not painting or no new cell is under the
     * pointer.
     */
    fun onDrag(
        cells: List<SelectionSwipe.Cell>,
        x: Float,
        y: Float,
    ): Event.Paint? {
        if (state != State.PAINTING) return null
        val start = downCell ?: return null
        val hit = SelectionSwipe.cellAfterDrift(
            cells,
            start = start,
            downX = downX,
            downY = downY,
            x = x,
            y = y,
            slopPx = touchSlopPx,
        )
        if (hit.index == lastPaintIndex) return null
        val ids = SelectionSwipe.idsInSpan(cells, lastPaintIndex, hit.index)
        lastPaintIndex = hit.index
        return ids.takeIf { it.isNotEmpty() }?.let { Event.Paint(it, paintAdd) }
    }

    /**
     * Pointer up. Returns a [Event.Tap] only for a short press released
     * within slop before the long-press timeout; a paint release or a scroll
     * is never a tap.
     */
    fun onUp(x: Float, y: Float): Event.Tap? {
        val wasPressed = state == State.PRESSED
        val cell = downCell
        state = State.IDLE
        if (!wasPressed) return null
        if (distance(x, y) > touchSlopPx) return null
        return Event.Tap(cell?.photoId)
    }

    fun onCancel() {
        state = State.IDLE
    }

    private fun distance(x: Float, y: Float): Float {
        val dx = x - downX
        val dy = y - downY
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}
