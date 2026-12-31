package com.pocketgallery.data.embedding

import kotlin.math.max
import kotlin.math.min

/** Pure, framework-free geometry for rectangular region similarity search. */
object RegionCrop {

    /** Minimum fraction of the image width/height for a usable selection. */
    const val MIN_EXTENT = 0.03f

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
                width >= MIN_EXTENT && height >= MIN_EXTENT
    }

    /** ContentScale.Fit placement of an image inside a canvas, in pixels. */
    data class Fit(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
    )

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
