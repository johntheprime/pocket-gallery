package com.pocketgallery.data.detection

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure YOLO preprocessing (letterbox resize + RGB NCHW float buffer) shared by
 * the detector and unit tests. Matches the usual Ultralytics letterbox: keep
 * aspect ratio inside the target square, center the image and pad with gray 114,
 * scale pixels to 0..1 RGB.
 */
object YoloPreprocess {

    const val PAD_VALUE = 114

    data class LetterboxPlan(
        val targetWidth: Int,
        val targetHeight: Int,
        val scaledWidth: Int,
        val scaledHeight: Int,
        val padLeft: Int,
        val padTop: Int,
        val scale: Float,
    )

    fun plan(srcWidth: Int, srcHeight: Int, targetWidth: Int, targetHeight: Int): LetterboxPlan {
        require(srcWidth > 0 && srcHeight > 0 && targetWidth > 0 && targetHeight > 0)
        val scale = min(targetWidth.toFloat() / srcWidth, targetHeight.toFloat() / srcHeight)
        val scaledW = (srcWidth * scale).roundToInt().coerceIn(1, targetWidth)
        val scaledH = (srcHeight * scale).roundToInt().coerceIn(1, targetHeight)
        return LetterboxPlan(
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            scaledWidth = scaledW,
            scaledHeight = scaledH,
            padLeft = (targetWidth - scaledW) / 2,
            padTop = (targetHeight - scaledH) / 2,
            scale = scale,
        )
    }

    /**
     * Convert [pixels] (already resized to [scaledWidth]x[scaledHeight], ARGB)
     * into a padded NCHW RGB float buffer of size `3 * targetWidth * targetHeight`.
     */
    fun toNchw(
        pixels: IntArray,
        scaledWidth: Int,
        scaledHeight: Int,
        plan: LetterboxPlan,
    ): FloatArray {
        require(pixels.size >= scaledWidth * scaledHeight) {
            "Pixel buffer too small: ${pixels.size} < ${scaledWidth * scaledHeight}"
        }
        val w = plan.targetWidth
        val h = plan.targetHeight
        val plane = w * h
        val pad = PAD_VALUE / 255f
        val out = FloatArray(3 * plane) { pad }
        for (y in 0 until scaledHeight) {
            val dy = y + plan.padTop
            if (dy < 0 || dy >= h) continue
            val srcRow = y * scaledWidth
            val dstRow = dy * w + plan.padLeft
            for (x in 0 until scaledWidth) {
                val dx = x + plan.padLeft
                if (dx < 0 || dx >= w) continue
                val argb = pixels[srcRow + x]
                val dst = dstRow + x
                out[dst] = ((argb ushr 16) and 0xFF) / 255f
                out[plane + dst] = ((argb ushr 8) and 0xFF) / 255f
                out[2 * plane + dst] = (argb and 0xFF) / 255f
            }
        }
        return out
    }
}
