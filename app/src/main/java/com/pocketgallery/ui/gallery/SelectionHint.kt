package com.pocketgallery.ui.gallery

/** Which helper line the selection top bar should show under its title/count. */
internal enum class SelectionHint {
    EMPTY,
    DRAG_DIRECTION,
    NONE,
}

internal fun selectionHint(selectionEmpty: Boolean, dragHintEnabled: Boolean): SelectionHint = when {
    selectionEmpty -> SelectionHint.EMPTY
    dragHintEnabled -> SelectionHint.DRAG_DIRECTION
    else -> SelectionHint.NONE
}
