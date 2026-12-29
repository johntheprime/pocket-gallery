package com.pocketgallery.ui.detail

/**
 * Navigation trail for the photo viewer: every list swap (linking neighbors,
 * finding similar photos, opening a result) pushes the previous frame, so
 * back always returns where the user came from and linking -> find similar ->
 * link ... can roam unlimitedly. Pure so the stack semantics are unit-tested.
 */
class ViewerTrail<T> {

    private val stack = ArrayDeque<T>()

    val canGoBack: Boolean get() = stack.isNotEmpty()

    val depth: Int get() = stack.size

    fun push(frame: T) {
        stack.addLast(frame)
    }

    /** Most recent frame without removing it (useful for threshold re-queries). */
    fun peek(): T? = stack.lastOrNull()

    fun pop(): T? = stack.removeLastOrNull()

    /** Drops every frame; returns true when there was a trail to clear. */
    fun clear(): Boolean {
        val hadFrames = stack.isNotEmpty()
        stack.clear()
        return hadFrames
    }
}
