package com.pocketgallery.data.compress

/**
 * Pure compression math (docs/PLAN.md phase 4): quality ladder 95 → 40 floor,
 * downscale via a max-dimension ladder, stop as soon as the target is met —
 * otherwise the best (smallest) result is kept. Readability beats the size
 * target (locked decision).
 */
object CompressionMath {

    const val QUALITY_START = 95
    const val QUALITY_FLOOR = 40
    const val QUALITY_STEP = 5

    /** Max-dimension ladder: original → progressively smaller, then stop. */
    val DIMENSION_LADDER = intArrayOf(4000, 3000, 2048, 1600, 1200, 960, 768, 640, 512, 384)

    /**
     * Decode cap: never decode an original larger than [MAX_DECODE_DIM] px on
     * its longest side. Compression targets are ≤ a few hundred KB, so keeping
     * >4096 px adds ~50 MB+ bitmaps per photo (the reported freeze / OS kill
     * prompt) with no visible benefit. The first ladder rung becomes
     * min(maxDim, cap), and `inSampleSize` handles the rest during decode.
     */
    const val MAX_DECODE_DIM = 4096

    fun decodeCap(maxDim: Int): Int = minOf(maxDim, MAX_DECODE_DIM).coerceAtLeast(1)

    /** Ladder entries that make sense for an image with this max dimension,
     *  largest (original) first: stop at the first rung that hits the target. */
    fun dimensionsFor(maxDim: Int): List<Int> =
        if (maxDim <= 0) emptyList()
        else listOf(maxDim) + DIMENSION_LADDER.filter { it < maxDim }

    /** Next quality below [q], or null when at/below the floor. */
    fun nextQuality(q: Int): Int? {
        val next = q - QUALITY_STEP
        return if (next >= QUALITY_FLOOR) next else null
    }

    /** Scaled dims keeping aspect ratio, longest side = [maxDim]. */
    fun downscale(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
        val longest = maxOf(width, height)
        if (longest <= 0 || width <= 0 || height <= 0) return 0 to 0
        if (longest <= maxDim) return width to height
        val ratio = maxDim.toFloat() / longest
        val w = (width * ratio).toInt().coerceAtLeast(1)
        val h = (height * ratio).toInt().coerceAtLeast(1)
        return w to h
    }

    /**
     * BitmapFactory inSampleSize hint for a decode whose longest side should
     * end up around [maxDim] (power of two; exact scale happens afterwards).
     */
    fun sampleSizeFor(width: Int, height: Int, maxDim: Int): Int {
        val longest = maxOf(width, height)
        if (longest <= maxDim) return 1
        var sample = 1
        while (longest / (sample * 2) >= maxDim) sample *= 2
        return sample
    }

    fun bytesToKb(bytes: Long): Long = bytes / 1024
}
