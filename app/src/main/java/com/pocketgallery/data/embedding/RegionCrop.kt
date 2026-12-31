package com.pocketgallery.data.embedding

import kotlin.math.max
import kotlin.math.min

/** Pure, framework-free geometry for rectangular region similarity search. */
object RegionCrop {

    /** Minimum fraction of the image width/height for a usable selection. */
    const val MIN_EXTENT = 0.03f
    /** Float rounding tolerance for clamp boundaries. */
    private const val VALID_EPS = 1e-4f

    /**
     * A rectangular selection in normalized `[0, 1]` coordinates of the
     * EXIF-upright (displayed) image, top-left origin. Shared by the viewer
     * gesture layer, the ONNX crop embedder, and the results overlays so a box
     * drawn on screen always maps to the exact same pixels that get embedded.
     */
    data class NormRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val height: Float get() = (bottom - top).coerceAtLeast(0f)

        /** Rejects taps/accidental slivers that would embed mostly noise. */
        val valid: Boolean
            get() = left >= 0f && top >= 0f && right <= 1f && bottom <= 1f &&
                width >= MIN_EXTENT - VALID_EPS && height >= MIN_EXTENT - VALID_EPS
    }

    /** ContentScale.Fit placement of an image inside a canvas, in pixels. */
    data class Fit(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
    )

    /** Which part of an existing selection a drag started on. */
    enum class Handle { NONE, MOVE, NW, N, NE, E, SE, S, SW, W }

    fun fit(
        canvasWidth: Float,
        canvasHeight: Float,
        imageWidth: Int,
        imageHeight: Int,
    ): Fit? {
        if (canvasWidth <= 0f || canvasHeight <= 0f || imageWidth <= 0 || imageHeight <= 0) {
            return null
        }
        val scale = min(
            canvasWidth / imageWidth.toFloat(),
            canvasHeight / imageHeight.toFloat(),
        )
        val w = imageWidth * scale
        val h = imageHeight * scale
        return Fit(
            left = (canvasWidth - w) * 0.5f,
            top = (canvasHeight - h) * 0.5f,
            width = w,
            height = h,
        )
    }

    /**
     * Normalizes a drag from [start] to [end] inside [fit]. Touches starting
     * outside the fitted image are ignored; the resulting box is clamped to
     * the image bounds and returns null when smaller than [MIN_EXTENT].
     */
    fun fromDrag(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        fit: Fit,
    ): NormRect? {
        if (fit.width <= 0f || fit.height <= 0f) return null
        if (startX < fit.left || startX > fit.left + fit.width ||
            startY < fit.top || startY > fit.top + fit.height
        ) return null
        fun nx(x: Float) = ((x - fit.left) / fit.width).coerceIn(0f, 1f)
        fun ny(y: Float) = ((y - fit.top) / fit.height).coerceIn(0f, 1f)
        val x1 = nx(startX)
        val y1 = ny(startY)
        val x2 = nx(endX)
        val y2 = ny(endY)
        return NormRect(
            left = min(x1, x2),
            top = min(y1, y2),
            right = max(x1, x2),
            bottom = max(y1, y2),
        ).takeIf { it.valid }
    }

    /**
     * Maps a normalized selection to pixel bounds `[left, top, right, bottom)`
     * on the EXIF-upright bitmap. Always at least 1 pixel in each axis.
     */
    fun pixelBounds(rect: NormRect, width: Int, height: Int): IntArray {
        require(width > 0 && height > 0) { "Invalid bitmap size: ${width}x$height" }
        val l = (rect.left * width).toInt().coerceIn(0, width - 1)
        val t = (rect.top * height).toInt().coerceIn(0, height - 1)
        val r = (rect.right * width).toInt().coerceIn(l + 1, width)
        val b = (rect.bottom * height).toInt().coerceIn(t + 1, height)
        return intArrayOf(l, t, r, b)
    }

    /** Pointer delta in canvas pixels converted to normalized image units. */
    fun normalizedDelta(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        fit: Fit,
    ): Pair<Float, Float> {
        if (fit.width <= 0f || fit.height <= 0f) return 0f to 0f
        return (endX - startX) / fit.width to (endY - startY) / fit.height
    }

    /**
     * Hit-tests a pointer position (canvas px) against an existing selection.
     * Corners and edges have a generous [hitPx] grab band; inside the box
     * moves it as a whole; far outside starts a fresh box.
     */
    fun handleAt(
        x: Float,
        y: Float,
        rect: NormRect,
        fit: Fit,
        hitPx: Float,
    ): Handle {
        val l = fit.left + rect.left * fit.width
        val t = fit.top + rect.top * fit.height
        val r = l + rect.width * fit.width
        val b = t + rect.height * fit.height
        val pad = hitPx.coerceAtLeast(0f)
        if (x < l - pad || x > r + pad || y < t - pad || y > b + pad) return Handle.NONE
        // Small boxes should move as a whole instead of being swallowed by
        // overlapping handle grab bands.
        val allowX = (r - l) >= pad * 3f
        val allowY = (b - t) >= pad * 3f
        val nearL = allowX && kotlin.math.abs(x - l) <= pad
        val nearR = allowX && kotlin.math.abs(x - r) <= pad
        val nearT = allowY && kotlin.math.abs(y - t) <= pad
        val nearB = allowY && kotlin.math.abs(y - b) <= pad
        return when {
            nearL && nearT -> Handle.NW
            nearR && nearT -> Handle.NE
            nearL && nearB -> Handle.SW
            nearR && nearB -> Handle.SE
            nearT -> Handle.N
            nearB -> Handle.S
            nearL -> Handle.W
            nearR -> Handle.E
            x in l..r && y in t..b -> Handle.MOVE
            else -> Handle.NONE
        }
    }

    /**
     * Applies a drag delta (normalized image units) to [original]. Moving keeps
     * the size and stays within the image; handle drags resize the affected
     * edges while enforcing [MIN_EXTENT] on both axes.
     */
    fun adjust(
        original: NormRect,
        handle: Handle,
        dx: Float,
        dy: Float,
    ): NormRect = when (handle) {
        Handle.NONE, Handle.MOVE -> {
            val shiftX = dx.coerceIn(-original.left, 1f - original.right)
            val shiftY = dy.coerceIn(-original.top, 1f - original.bottom)
            NormRect(
                left = original.left + shiftX,
                top = original.top + shiftY,
                right = original.right + shiftX,
                bottom = original.bottom + shiftY,
            )
        }
        Handle.NW -> NormRect(
            left = (original.left + dx).coerceIn(0f, original.right - MIN_EXTENT),
            top = (original.top + dy).coerceIn(0f, original.bottom - MIN_EXTENT),
            right = original.right,
            bottom = original.bottom,
        )
        Handle.NE -> NormRect(
            left = original.left,
            top = (original.top + dy).coerceIn(0f, original.bottom - MIN_EXTENT),
            right = (original.right + dx).coerceIn(original.left + MIN_EXTENT, 1f),
            bottom = original.bottom,
        )
        Handle.SW -> NormRect(
            left = (original.left + dx).coerceIn(0f, original.right - MIN_EXTENT),
            top = original.top,
            right = original.right,
            bottom = (original.bottom + dy).coerceIn(original.top + MIN_EXTENT, 1f),
        )
        Handle.SE -> NormRect(
            left = original.left,
            top = original.top,
            right = (original.right + dx).coerceIn(original.left + MIN_EXTENT, 1f),
            bottom = (original.bottom + dy).coerceIn(original.top + MIN_EXTENT, 1f),
        )
        Handle.N -> original.copy(
            top = (original.top + dy).coerceIn(0f, original.bottom - MIN_EXTENT),
        )
        Handle.S -> original.copy(
            bottom = (original.bottom + dy).coerceIn(original.top + MIN_EXTENT, 1f),
        )
        Handle.W -> original.copy(
            left = (original.left + dx).coerceIn(0f, original.right - MIN_EXTENT),
        )
        Handle.E -> original.copy(
            right = (original.right + dx).coerceIn(original.left + MIN_EXTENT, 1f),
        )
    }

    /**
     * Projects an upright-normalized selection onto a square thumbnail drawn
     * with ContentScale.Cover (center crop), used by the results source card.
     */
    fun coverRect(rect: NormRect, imageWidth: Int, imageHeight: Int): NormRect {
        val short = minOf(imageWidth, imageHeight).toFloat()
        if (short <= 0f) return rect
        val sx = imageWidth / short
        val sy = imageHeight / short
        fun mapX(u: Float) = ((1f - sx) * 0.5f + u * sx).coerceIn(0f, 1f)
        fun mapY(v: Float) = ((1f - sy) * 0.5f + v * sy).coerceIn(0f, 1f)
        return NormRect(
            left = mapX(rect.left),
            top = mapY(rect.top),
            right = mapX(rect.right),
            bottom = mapY(rect.bottom),
        )
    }
}
