package com.pocketgallery.ui.detail

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure background-cutout math for the overlay compare (F113).
 *
 * Detects the photo's background color from the border pixels (frames,
 * screenshots and product shots sit on a near-uniform rim) and converts every
 * pixel near that color to transparent, leaving only the objects/frame. The
 * keyed layer over the original then shows the subject for pixel-by-pixel
 * comparison without the background hiding the photo underneath.
 *
 * Keying uses the RGB distance from the detected background color — not just
 * luminance — so a white (or black, or colored) rim is keyed equally well.
 * Framework-free so Android and JVM unit tests execute identical code.
 */
object CompareCutout {

    /** Blend width above the tolerance where alpha ramps from 0 to opaque. */
    const val DEFAULT_SOFT_EDGE = 0.10f

    /** Max normalized RGB distance between two colors (sqrt(3) scaled to 0..1). */
    private const val RGB_DISTANCE_SCALE = 1.7320508f

    /**
     * Average RGB color (components in 0..1) of the image border — the
     * background the cutout should remove.
     */
    fun borderAverageColor(pixels: IntArray, width: Int, height: Int): FloatArray {
        require(width > 0 && height > 0) { "Invalid size: ${width}x$height" }
        require(pixels.size >= width * height) {
            "Pixel buffer too small: ${pixels.size} < ${width * height}"
        }
        var r = 0f
        var g = 0f
        var b = 0f
        var n = 0
        fun add(px: Int) {
            r += ((px ushr 16) and 0xFF) / 255f
            g += ((px ushr 8) and 0xFF) / 255f
            b += (px and 0xFF) / 255f
            n++
        }
        for (x in 0 until width) {
            add(pixels[x])
            add(pixels[(height - 1) * width + x])
        }
        for (y in 0 until height) {
            add(pixels[y * width])
            add(pixels[y * width + width - 1])
        }
        return floatArrayOf(r / n, g / n, b / n)
    }

    /**
     * Alpha (0..255) for one pixel given the background color: fully
     * transparent within [tolerance] of the background, fully opaque beyond
     * `tolerance + [softEdge]`, linear ramp in between.
     */
    fun alphaFor(
        r: Float,
        g: Float,
        b: Float,
        bgR: Float,
        bgG: Float,
        bgB: Float,
        tolerance: Float,
        softEdge: Float = DEFAULT_SOFT_EDGE,
    ): Int {
        val dr = r - bgR
        val dg = g - bgG
        val db = b - bgB
        val dist = sqrt(dr * dr + dg * dg + db * db) / RGB_DISTANCE_SCALE
        val t = tolerance.coerceIn(0f, 0.9f)
        val soft = softEdge.coerceAtLeast(1e-3f)
        val a = ((dist - t) / soft).coerceIn(0f, 1f)
        return (a * 255f).roundToInt()
    }

    /**
     * In-place cutout: rewrites only the alpha channel of [pixels], keeping
     * RGB untouched. The background color is detected from the border first,
     * so no separate background sample is needed.
     */
    fun apply(
        pixels: IntArray,
        width: Int,
        height: Int,
        tolerance: Float,
        softEdge: Float = DEFAULT_SOFT_EDGE,
    ) {
        val bg = borderAverageColor(pixels, width, height)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            val a = alphaFor(r, g, b, bg[0], bg[1], bg[2], tolerance, softEdge)
            pixels[i] = (px and 0x00FFFFFF) or (a shl 24)
        }
    }
}
