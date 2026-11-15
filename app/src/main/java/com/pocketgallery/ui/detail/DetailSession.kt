package com.pocketgallery.ui.detail

/**
 * Pager bookkeeping for the detail viewer.
 *
 * [startIndex] is the target the viewer was opened on and must stay immutable:
 * the pager's `currentPage` snapshot emits 0 before the initial jump, and
 * overwriting the start target there made every tap open the first photo.
 */
class DetailSession(
    photoIds: List<Long>,
    startIndex: Int,
) {
    val startIndex: Int =
        if (photoIds.isEmpty()) 0 else startIndex.coerceIn(0, photoIds.lastIndex)

    var currentIndex: Int = this.startIndex
        private set

    fun select(index: Int) {
        currentIndex = index
    }
}
