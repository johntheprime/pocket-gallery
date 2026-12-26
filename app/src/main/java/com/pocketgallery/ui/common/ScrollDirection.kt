package com.pocketgallery.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/**
 * Scroll-direction detector for auto-hiding the floating dock.
 * Works on `(firstVisibleItemIndex, firstVisibleItemScrollOffset)` pairs.
 *
 * [DOWN] means the user swipes up to browse further down the list; [UP] means
 * swiping down toward the top.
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

/** Hide the dock when browsing forward, show it again on the way back up. */
fun dockVisibleAfterScroll(current: Boolean, direction: Int): Boolean = when (direction) {
    ScrollDirection.DOWN -> false
    ScrollDirection.UP -> true
    else -> current
}

/** Reports scroll direction from a [LazyListState] to the host dock policy. */
@Composable
fun ReportScrollDirection(
    state: LazyListState,
    onDirection: (Int) -> Unit,
) = ReportScrollDirection(
    index = state.firstVisibleItemIndex,
    offset = state.firstVisibleItemScrollOffset,
    onDirection = onDirection,
)

/** Reports scroll direction from a [LazyGridState] to the host dock policy. */
@Composable
fun ReportScrollDirection(
    state: LazyGridState,
    onDirection: (Int) -> Unit,
) = ReportScrollDirection(
    index = state.firstVisibleItemIndex,
    offset = state.firstVisibleItemScrollOffset,
    onDirection = onDirection,
)

@Composable
private fun ReportScrollDirection(
    index: Int,
    offset: Int,
    onDirection: (Int) -> Unit,
) {
    val previous = remember { mutableStateOf(index to offset) }
    LaunchedEffect(index, offset) {
        val (prevIndex, prevOffset) = previous.value
        val direction = ScrollDirection.of(prevIndex, prevOffset, index, offset)
        previous.value = index to offset
        if (direction != ScrollDirection.NONE) onDirection(direction)
    }
}
