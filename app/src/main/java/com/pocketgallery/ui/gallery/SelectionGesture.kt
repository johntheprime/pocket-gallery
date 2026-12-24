package com.pocketgallery.ui.gallery

/**
 * One pointer-layer selection state machine for the photo grid.
 *
 * States: IDLE → PRESSED (finger down on a cell) → either
 *  - SCROLLING: the gesture became a drag that belongs to the grid — any
 *    movement past touch slop outside selection mode, or a vertically
 *    dominant drag in selection mode; it can never select anything, or
 *  - PAINTING: a horizontal-dominant drag in selection mode (selects or
 *    deselects from the down cell and paints across the span), or a
 *    stationary long press outside selection mode, or
 *  - Tap: released while still within slop (outside selection mode) — in
 *    selection mode a tap just picks/toggles the touched photo.
 *
 * Keeping this pure makes the gesture contract unit-testable and removes the
 * "swallow the next tap" hack: a paint gesture's release is consumed by the
 * same state machine and can never be dispatched as a tap.
 */
class SelectionGesture(private val touchSlopPx: Float) {

    enum class State { IDLE, PRESSED, PAINTING, SCROLLING }

    sealed interface Event {
        /** A short tap on [photoId] (null when down landed on a header/gap). */
        data class Tap(val photoId: Long?) : Event

        /** Select ([add] = true) or deselect these photo ids. */
        data class Paint(val ids: List<Long>, val add: Boolean) : Event
    }

    /** What a move event means for the caller. */
    sealed interface MoveResult {
        /** Still within touch slop; keep waiting. */
        data object None : MoveResult

        /** The grid should scroll this gesture; never consume it. */
        data object Scroll : MoveResult

        /** Selection mode horizontal drag: paint these ids now (state is now PAINTING). */
        data class StartPaint(val ids: List<Long>, val add: Boolean) : MoveResult
    }

    var state: State = State.IDLE
        private set

    private var downX = 0f
    private var downY = 0f
    private var downCell: SelectionSwipe.Cell? = null
    private var paintAdd = false
    private var lastPaintIndex = -1
    private var selectMode = false
    private var longPressArmed = true

    /**
     * New gesture; [cells] are the visible photo cells at down time.
     *
     * Nothing is painted on touch-down. In [selectMode] a tap (release within
     * slop) picks the touched photo, a left/right drag selects from the
     * touched cell (see [onMove]), and an up/down drag is a scroll. Outside
     * selection mode a long press starts selection painting.
     */
    fun onDown(
        x: Float,
        y: Float,
        cells: List<SelectionSwipe.Cell>,
        selectMode: Boolean = false,
        selection: Set<Long> = emptySet(),
        longPressEnabled: Boolean = true,
        suppressLongPress: Boolean = false,
    ) {
        downX = x
        downY = y
        downCell = SelectionSwipe.cellAt(cells, x, y)
        paintAdd = false
        lastPaintIndex = -1
        this.selectMode = selectMode
        longPressArmed = longPressEnabled && !suppressLongPress && !selectMode
        state = State.PRESSED
    }

    /** Whether a stationary long press may arm selection for this gesture. */
    fun canLongPress(): Boolean = longPressArmed && state == State.PRESSED

    /**
     * Pointer moved. Returns [MoveResult.Scroll] once the gesture belongs to
     * the grid (vertical movement, or any movement outside selection mode),
     * or [MoveResult.StartPaint] when a left/right-dominant selection-mode
     * drag starts painting from the down cell. Staying within slop returns
     * [MoveResult.None].
     */
    fun onMove(
        x: Float,
        y: Float,
        cells: List<SelectionSwipe.Cell>,
        selection: Set<Long> = emptySet(),
    ): MoveResult {
        if (state != State.PRESSED) return MoveResult.None
        val dx = x - downX
        val dy = y - downY
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        if (distance <= touchSlopPx) return MoveResult.None
        if (selectMode) {
            val cell = downCell
            val horizontal = kotlin.math.abs(dx) > kotlin.math.abs(dy)
            if (cell != null && horizontal) {
                paintAdd = SelectionSwipe.selectMode(selection, cell.photoId)
                val hit = SelectionSwipe.cellAt(cells, x, y)
                val through = hit ?: cell
                lastPaintIndex = through.index
                val ids = SelectionSwipe.idsInSpan(cells, cell.index, through.index)
                    .ifEmpty { listOf(cell.photoId) }
                state = State.PAINTING
                return MoveResult.StartPaint(ids, paintAdd)
            }
        }
        state = State.SCROLLING
        return MoveResult.Scroll
    }

    /**
     * Long-press timeout elapsed while still pressed. Returns the initial
     * paint selection outside selection mode, or null when the down landed on
     * a header/gap, when the gesture already became a scroll, or in explicit
     * selection mode (where a tap picks and a horizontal drag paints, so
     * holding still must never block a later scroll).
     */
    fun onLongPress(selection: Set<Long>): Event.Paint? {
        if (!canLongPress()) return null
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
     * within slop; a paint release or a scroll is never a tap. In selection
     * mode the caller turns this tap into a pick/toggle.
     */
    fun onUp(x: Float, y: Float): Event.Tap? {
        val wasPressed = state == State.PRESSED
        val cell = downCell
        state = State.IDLE
        if (!wasPressed) return null
        val dx = x - downX
        val dy = y - downY
        if (kotlin.math.sqrt(dx * dx + dy * dy) > touchSlopPx) return null
        return Event.Tap(cell?.photoId)
    }

    fun onCancel() {
        state = State.IDLE
    }

    companion object {
        /** Brief pause after a scroll while stopping a fling is not a long press. */
        const val SCROLL_PAUSE_COOLDOWN_MS = 450L

        fun suppressLongPressAfterScroll(nowMs: Long, lastScrollEndMs: Long): Boolean =
            lastScrollEndMs > 0L && nowMs - lastScrollEndMs < SCROLL_PAUSE_COOLDOWN_MS
    }
}
