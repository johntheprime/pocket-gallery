package com.pocketgallery.data.embedding

/**
 * Pure preprocessing math for MobileCLIP-S0 image input.
 *
 * Model input: 136x136 RGB, NCHW float32, raw 0..1 channel values. The bundled
 * ONNX vision graph contains its own CLIP mean/std normalization + projection,
 * so applying mean/std here as well would double-normalize and destroy the
 * embedding (verified: double normalization collapses similarity to ~0.9 for
 * unrelated photos).
 * The Android Bitmap decode/scale happens in the pipeline; this class owns the
 * size math, EXIF orientation geometry, alpha compositing, and pixel conversion
 * so it stays framework-free and testable.
 */
object ImagePreprocessor {

    const val INPUT_SIZE = 136

    // No extra normalization: the ONNX graph already bakes in CLIP mean/std.
    val MEAN = floatArrayOf(0f, 0f, 0f)
    val STD = floatArrayOf(1f, 1f, 1f)

    // EXIF orientation constants mirroring androidx.exifinterface.media.ExifInterface
    const val ORIENTATION_NORMAL = 1
    const val ORIENTATION_FLIP_HORIZONTAL = 2
    const val ORIENTATION_ROTATE_180 = 3
    const val ORIENTATION_FLIP_VERTICAL = 4
    const val ORIENTATION_TRANSPOSE = 5
    const val ORIENTATION_ROTATE_90 = 6
    const val ORIENTATION_TRANSVERSE = 7
    const val ORIENTATION_ROTATE_270 = 8

    data class ResizePlan(
        val srcWidth: Int,
        val srcHeight: Int,
        val scaledWidth: Int,
        val scaledHeight: Int,
        val cropX: Int,
        val cropY: Int,
        val cropSize: Int,
    )

    data class OrientedBuffer(
        val pixels: IntArray,
        val width: Int,
        val height: Int,
    )

    /** True when the EXIF orientation swaps width and height. */
    fun swapsDimensions(exifOrientation: Int): Boolean =
        exifOrientation == ORIENTATION_TRANSPOSE ||
            exifOrientation == ORIENTATION_ROTATE_90 ||
            exifOrientation == ORIENTATION_TRANSVERSE ||
            exifOrientation == ORIENTATION_ROTATE_270

    /**
     * Pure JVM-testable EXIF orientation transform for an ARGB pixel buffer.
     * Transforms raw sensor pixels into upright display orientation.
     */
    fun orientArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        exifOrientation: Int,
    ): OrientedBuffer {
        require(width > 0 && height > 0) { "Invalid size: ${width}x$height" }
        require(pixels.size >= width * height) { "Buffer too small" }
        if (exifOrientation <= ORIENTATION_NORMAL || exifOrientation > ORIENTATION_ROTATE_270) {
            return OrientedBuffer(pixels, width, height)
        }
        val outW = if (swapsDimensions(exifOrientation)) height else width
        val outH = if (swapsDimensions(exifOrientation)) width else height
        val out = IntArray(outW * outH)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val px = pixels[row + x]
                val dx: Int
                val dy: Int
                when (exifOrientation) {
                    ORIENTATION_FLIP_HORIZONTAL -> {
                        dx = width - 1 - x; dy = y
                    }
                    ORIENTATION_ROTATE_180 -> {
                        dx = width - 1 - x; dy = height - 1 - y
                    }
                    ORIENTATION_FLIP_VERTICAL -> {
                        dx = x; dy = height - 1 - y
                    }
                    ORIENTATION_TRANSPOSE -> {
                        dx = y; dy = x
                    }
                    ORIENTATION_ROTATE_90 -> {
                        dx = height - 1 - y; dy = x
                    }
                    ORIENTATION_TRANSVERSE -> {
                        dx = height - 1 - y; dy = width - 1 - x
                    }
                    ORIENTATION_ROTATE_270 -> {
                        dx = y; dy = width - 1 - x
                    }
                    else -> {
                        dx = x; dy = y
                    }
                }
                out[dy * outW + dx] = px
            }
        }
        return OrientedBuffer(out, outW, outH)
    }

    /**
     * Resize so the short side == [target], then center-crop [target]x[target].
     * Matches the common CLIP/MobileCLIP preprocessing contract.
     */
    fun plan(srcWidth: Int, srcHeight: Int, target: Int = INPUT_SIZE): ResizePlan {
        require(srcWidth > 0 && srcHeight > 0) { "Invalid source size: ${srcWidth}x$srcHeight" }
        require(target > 0) { "Invalid target: $target" }
        val scaledW: Int
        val scaledH: Int
        if (srcWidth < srcHeight) {
            scaledW = target
            scaledH = ((srcHeight.toFloat() / srcWidth.toFloat()) * target).toInt().coerceAtLeast(target)
        } else {
            scaledH = target
            scaledW = ((srcWidth.toFloat() / srcHeight.toFloat()) * target).toInt().coerceAtLeast(target)
        }
        val cropX = ((scaledW - target) / 2).coerceAtLeast(0)
        val cropY = ((scaledH - target) / 2).coerceAtLeast(0)
        return ResizePlan(srcWidth, srcHeight, scaledW, scaledH, cropX, cropY, target)
    }

    /**
     * Convert ARGB pixels (row-major, [width]x[height]) to normalized NCHW RGB
     * float buffer for a [cropSize]x[cropSize] crop starting at ([cropX],[cropY]).
     *
     * Translucent pixels (`alpha < 255`) are deterministically composited over a
     * white background so PNG transparency does not yield decoder-dependent RGB.
     */
    fun normalizeArgb(
        pixels: IntArray,
        width: Int,
        height: Int,
        cropX: Int,
        cropY: Int,
        cropSize: Int = INPUT_SIZE,
        mean: FloatArray = MEAN,
        std: FloatArray = STD,
    ): FloatArray {
        require(width > 0 && height > 0) { "Invalid size: ${width}x$height" }
        require(pixels.size >= width * height) {
            "Pixel buffer too small: ${pixels.size} < ${width * height}"
        }
        require(cropX >= 0 && cropY >= 0 && cropX + cropSize <= width && cropY + cropSize <= height) {
            "Crop ${cropSize}x$cropSize+$cropX+$cropY outside ${width}x$height"
        }
        require(mean.size == 3 && std.size == 3) { "Mean/std must have 3 channels" }
        val plane = cropSize * cropSize
        val out = FloatArray(3 * plane)
        for (y in 0 until cropSize) {
            val srcRow = (cropY + y) * width
            for (x in 0 until cropSize) {
                val argb = pixels[srcRow + cropX + x]
                val a = (argb ushr 24) and 0xFF
                var ri = (argb ushr 16) and 0xFF
                var gi = (argb ushr 8) and 0xFF
                var bi = argb and 0xFF
                if (a < 255) {
                    val invA = 255 - a
                    ri = (ri * a + 255 * invA) / 255
                    gi = (gi * a + 255 * invA) / 255
                    bi = (bi * a + 255 * invA) / 255
                }
                val r = ri / 255f
                val g = gi / 255f
                val b = bi / 255f
                val dst = y * cropSize + x
                out[dst] = (r - mean[0]) / std[0]
                out[plane + dst] = (g - mean[1]) / std[1]
                out[2 * plane + dst] = (b - mean[2]) / std[2]
            }
        }
        return out
    }
}
