package com.pocketgallery.data.ocr

import androidx.exifinterface.media.ExifInterface

/**
 * Maps engine-space boxes (EXIF-rotated / displayed space) into NORMALIZED
 * ORIGINAL-orientation space, as 0..10000 integer quads. Every ocr_lines row
 * is stored in this space, so the phase-3 overlay and any future search
 * highlight need no per-photo EXIF logic.
 */
object BoxNormalizer {

    const val SCALE = 10000

    data class NormalizedBox(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    /**
     * MediaStore WIDTH/HEIGHT are the raw pixel dimensions. The OCR engine and
     * Coil both apply EXIF orientation, so for 90°/270° (and the transposed
     * variants) the axes of the *displayed* image are swapped.
     */
    fun displayedSize(width: Int, height: Int, orientation: Int): Pair<Int, Int> =
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
            -> height to width
            else -> width to height
        }

    /**
     * @param orientation EXIF orientation constant
     * ([androidx.exifinterface.media.ExifInterface.ORIENTATION_*]).
     */
    fun normalize(
        box: OcrBox,
        displayedWidth: Int,
        displayedHeight: Int,
        orientation: Int,
    ): NormalizedBox {
        if (displayedWidth <= 0 || displayedHeight <= 0) return NormalizedBox(0, 0, 0, 0)
        val nx1 = clamp((box.left.toFloat() / displayedWidth))
        val nx2 = clamp((box.right.toFloat() / displayedWidth))
        val ny1 = clamp((box.top.toFloat() / displayedHeight))
        val ny2 = clamp((box.bottom.toFloat() / displayedHeight))
        val xMin = minOf(nx1, nx2)
        val xMax = maxOf(nx1, nx2)
        val yMin = minOf(ny1, ny2)
        val yMax = maxOf(ny1, ny2)

        val (oxMin, oxMax, oyMin, oyMax) = toOriginalSpace(xMin, xMax, yMin, yMax, orientation)

        return NormalizedBox(
            left = (oxMin * SCALE).toInt().coerceIn(0, SCALE),
            top = (oyMin * SCALE).toInt().coerceIn(0, SCALE),
            right = (oxMax * SCALE).toInt().coerceIn(0, SCALE),
            bottom = (oyMax * SCALE).toInt().coerceIn(0, SCALE),
        )
    }

    private fun toOriginalSpace(
        xMin: Float,
        xMax: Float,
        yMin: Float,
        yMax: Float,
        orientation: Int,
    ): FloatArray = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
            floatArrayOf(1f - xMax, 1f - xMin, 1f - yMax, 1f - yMin)
        // Displayed = original rotated 90° CW: rotated nx = 1 - orig ny,
        // rotated ny = orig nx → invert for original coords.
        ExifInterface.ORIENTATION_ROTATE_90 ->
            floatArrayOf(yMin, yMax, 1f - xMax, 1f - xMin)
        ExifInterface.ORIENTATION_ROTATE_270 ->
            floatArrayOf(1f - yMax, 1f - yMin, xMin, xMax)
        // TRANSPOSE / TRANSVERSE are rare; approximate with the closest pure
        // rotation so the overlay stays close enough to be usable.
        ExifInterface.ORIENTATION_TRANSPOSE ->
            floatArrayOf(yMin, yMax, 1f - xMax, 1f - xMin)
        ExifInterface.ORIENTATION_TRANSVERSE ->
            floatArrayOf(1f - yMax, 1f - yMin, xMin, xMax)
        else -> floatArrayOf(xMin, xMax, yMin, yMax) // 0°, flips, undefined
    }

    /** Inverse of [toOriginalSpace]: normalized original → displayed space. */
    fun toDisplayedSpace(
        box: NormalizedBox,
        orientation: Int,
    ): NormalizedBox {
        val ox1 = box.left.toFloat() / SCALE
        val ox2 = box.right.toFloat() / SCALE
        val oy1 = box.top.toFloat() / SCALE
        val oy2 = box.bottom.toFloat() / SCALE
        val xMin = minOf(ox1, ox2)
        val xMax = maxOf(ox1, ox2)
        val yMin = minOf(oy1, oy2)
        val yMax = maxOf(oy1, oy2)

        val (dxMin, dxMax, dyMin, dyMax) = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_HORIZONTAL ->
                floatArrayOf(1f - xMax, 1f - xMin, 1f - yMax, 1f - yMin)
            ExifInterface.ORIENTATION_ROTATE_90 ->
                floatArrayOf(1f - yMax, 1f - yMin, xMin, xMax)
            ExifInterface.ORIENTATION_ROTATE_270 ->
                floatArrayOf(yMin, yMax, 1f - xMax, 1f - xMin)
            ExifInterface.ORIENTATION_TRANSPOSE ->
                floatArrayOf(1f - yMax, 1f - yMin, xMin, xMax)
            ExifInterface.ORIENTATION_TRANSVERSE ->
                floatArrayOf(yMin, yMax, 1f - xMax, 1f - xMin)
            else -> floatArrayOf(xMin, xMax, yMin, yMax)
        }
        return NormalizedBox(
            left = (dxMin * SCALE).toInt().coerceIn(0, SCALE),
            top = (dyMin * SCALE).toInt().coerceIn(0, SCALE),
            right = (dxMax * SCALE).toInt().coerceIn(0, SCALE),
            bottom = (dyMax * SCALE).toInt().coerceIn(0, SCALE),
        )
    }

    private fun clamp(v: Float): Float = v.coerceIn(0f, 1f)
}
