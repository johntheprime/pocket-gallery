package com.pocketgallery.data.embedding

import kotlin.math.min

/**
 * Pure-Kotlin, offline canonical ROI color/texture descriptor (`roi-color-hsv-v1`).
 *
 * A compact 44-dimensional L2-normalized HSV color histogram computed over the
 * SAME canonical foreground ROI buffer that [ShapeDescriptor] uses for its
 * gradient-orientation histogram, so shape and tone describe the identical
 * pixels and can be blended without re-decoding or re-resampling.
 *
 * Structure: 2x2 spatial cells x (8 hue bins + 3 achromatic value bins).
 *
 * Design properties:
 * - Chromatic pixels (weighted by saturation x value) vote into hue bins, so a
 *   gold frame never collides with a matte-black one the way unsigned-gradient
 *   HOG bins do; achromatic pixels (weighted by (1 - saturation) x value) vote
 *   into dark/mid/light bins so black vs silver is still separable.
 * - Rotation- and translation-invariant (coarse 2x2 cells only break mirror
 *   symmetry, never rotation), which is exactly the axis the shape descriptor
 *   already covers.
 * - Zero extra ONNX inference and framework-free, so Android and JVM
 *   unit/parity tests execute identical code.
 *
 * Python parity spec (for `scripts/benchmark-similarity.py` recalibration):
 * for each pixel with rgb in [0, 1]: v = max(r, g, b); s = (v - min) / v
 * (0 when v == 0); hue = standard HSV hue in [0, 1) (red at 0, 1/6 steps);
 * chromatic weight = s * v votes into `hue_bin = floor(hue * 8)` clamped to
 * [0, 7]; achromatic weight = (1 - s) * v votes into
 * `value_bin = floor(v * 3)` clamped to [0, 2]; cell = (row / cellSize) x
 * (col / cellSize) over 2x2 cells; final vector L2-normalized.
 */
object TextureDescriptor {

    const val FEATURE_VERSION = "roi-color-hsv-v1"

    /** Version of the ROI CLIP second-pass embedding stored next to the HOG. */
    const val ROI_CLIP_VERSION = "roi-clip-v1"

    /**
     * Version of the whole shape sidecar row (HOG vector + texture vector +
     * optional ROI CLIP embedding). Stored in
     * `photo_shape_features.featureVersion`; a change invalidates pending rows
     * and the embedding index fingerprint so stale sidecars are rebuilt
     * instead of silently ranking badly.
     */
    const val INDEX_VERSION =
        "${ShapeDescriptor.FEATURE_VERSION}+$FEATURE_VERSION+$ROI_CLIP_VERSION"

    const val CELLS = 2
    const val HUE_BINS = 8
    const val ACHROMA_BINS = 3
    const val BIN_GROUPS = HUE_BINS + ACHROMA_BINS // 11
    const val DIM = CELLS * CELLS * BIN_GROUPS // 44

    /**
     * Extracts the texture descriptor from the canonical square ROI RGB buffer
     * ([size] x [size], 3 floats/pixel interleaved, values in `[0, 1]`) — the
     * same buffer [ShapeDescriptor] derives its canonical HOG from.
     */
    fun extractFromRoi(rgb: FloatArray, size: Int): FloatArray {
        require(size > 0) { "Invalid ROI size: $size" }
        require(rgb.size >= size * size * 3) {
            "ROI buffer too small: ${rgb.size} < ${size * size * 3}"
        }
        val desc = FloatArray(DIM)
        val cellF = size.toFloat() / CELLS.toFloat()
        for (y in 0 until size) {
            val cy = min(CELLS - 1, (y / cellF).toInt())
            for (x in 0 until size) {
                val off = (y * size + x) * 3
                val r = rgb[off]
                val g = rgb[off + 1]
                val b = rgb[off + 2]
                val v = maxOf(r, g, b)
                if (v <= 0f) continue
                val mn = minOf(r, g, b)
                val s = (v - mn) / v
                val delta = v - mn
                // Standard HSV hue in [0, 1); red at 0. `+6` keeps the red
                // sector (max == r, g < b) wrapping to the top bins instead of
                // clamping onto bin 0.
                val hue: Float = when (v) {
                    r -> {
                        val m = (g - b) / delta + 6f
                        (if (m >= 6f) m - 6f else m) / 6f
                    }
                    g -> ((b - r) / delta + 2f) / 6f
                    else -> ((r - g) / delta + 4f) / 6f
                }
                val cx = min(CELLS - 1, (x / cellF).toInt())
                val base = (cy * CELLS + cx) * BIN_GROUPS
                val hueBin = (hue * HUE_BINS).toInt().coerceIn(0, HUE_BINS - 1)
                desc[base + hueBin] += s * v
                val achBin = min(ACHROMA_BINS - 1, (v * ACHROMA_BINS).toInt())
                desc[base + HUE_BINS + achBin] += (1f - s) * v
            }
        }
        return VectorMath.normalize(desc)
    }
}
