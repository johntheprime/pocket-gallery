package com.pocketgallery.ui.gallery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/**
 * Slim draggable fast-scroll thumb. Tapping or dragging anywhere on the lane
 * jumps proportionally through the grid; it shows only while the grid is
 * scrolling or the thumb itself is being dragged (no post-scroll linger).
 */
@Composable
fun FastScrollBar(
    itemCount: Int,
    currentIndex: Int,
    visible: Boolean,
    onScrollTo: (Int) -> Unit,
    onInteraction: () -> Unit,
    onDragStateChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(100)),
        exit = fadeOut(tween(90)),
        modifier = modifier,
    ) {
        val fraction = FastScroll.fractionForItem(currentIndex, itemCount)
        val trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.30f)
        val thumbColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f)
        Canvas(
            Modifier
                .fillMaxHeight()
                .width(36.dp)
                .pointerInput(itemCount) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onDragStateChange(true)
                        onInteraction()
                        val height = size.height
                        if (height > 0f) {
                            onScrollTo(
                                FastScroll.itemForFraction(down.position.y / height, itemCount),
                            )
                        }
                        down.consume()
                        var pressed = true
                        while (pressed) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            pressed = change.pressed
                            if (pressed) {
                                onInteraction()
                                val h = size.height
                                if (h > 0f) {
                                    onScrollTo(
                                        FastScroll.itemForFraction(change.position.y / h, itemCount),
                                    )
                                }
                                change.consume()
                            }
                        }
                        onDragStateChange(false)
                    }
                },
        ) {
            val trackW = 3.dp.toPx()
            val cx = size.width / 2f
            val thumbH = 56.dp.toPx()
            val thumbW = 6.dp.toPx()
            val inset = 4.dp.toPx()
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(cx - trackW / 2f, inset),
                size = Size(trackW, (size.height - inset * 2f).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(trackW, trackW),
            )
            val travel = (size.height - thumbH).coerceAtLeast(1f)
            val y = (fraction * travel).coerceIn(0f, travel)
            drawRoundRect(
                color = thumbColor,
                topLeft = Offset(cx - thumbW / 2f, y),
                size = Size(thumbW, thumbH),
                cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f),
            )
        }
    }
}
