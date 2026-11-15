package com.pocketgallery.ui.gallery

/**
 * Scroll-direction detector for auto-hiding the bottom navigation.
 * Works on `(firstVisibleItemIndex, firstVisibleItemScrollOffset)` pairs.
 */
object ScrollDirection {

    const val NONE = 0
    const val DOWN = 1
    const val UP = -1

    fun of(
        previousIndex: Int,
        previousOffset: Int,
        index: Int,
        offset: Int,
        threshold: Int = 12,
    ): Int = when {
        index > previousIndex -> DOWN
        index < previousIndex -> UP
        offset - previousOffset > threshold -> DOWN
        previousOffset - offset > threshold -> UP
        else -> NONE
    }
}
