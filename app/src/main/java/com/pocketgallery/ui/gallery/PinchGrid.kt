package com.pocketgallery.ui.gallery

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Accumulates pinch zoom deltas into one density step.
 * +1 = pinch-in (more, smaller cells); -1 = pinch-out (fewer, larger cells).
 */
class GridPinch(
    private val zoomOutThreshold: Float = 0.85f,
    private val zoomInThreshold: Float = 1.20f,
) {
    private var accumulated = 1f

    fun onZoom(zoom: Float): Int {
        accumulated *= zoom
        if (accumulated <= zoomOutThreshold) {
            accumulated = 1f
            return 1
        }
        if (accumulated >= zoomInThreshold) {
            accumulated = 1f
            return -1
        }
        return 0
    }

    fun reset() {
        accumulated = 1f
    }
}

/**
 * Two-finger pinch on a grid. Single-pointer events are left untouched so
 * normal scrolling still reaches `LazyVerticalGrid`.
 */
fun Modifier.pinchDensity(
    pinch: GridPinch,
    onMoreColumns: () -> Unit,
    onFewerColumns: () -> Unit,
): Modifier = pointerInput(pinch) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        do {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } >= 2) {
                val zoom = event.calculateZoom()
                if (zoom != 1f) {
                    when (pinch.onZoom(zoom)) {
                        1 -> onMoreColumns()
                        -1 -> onFewerColumns()
                    }
                    event.changes.forEach { it.consume() }
                }
            }
        } while (event.changes.any { it.pressed })
        pinch.reset()
    }
}
