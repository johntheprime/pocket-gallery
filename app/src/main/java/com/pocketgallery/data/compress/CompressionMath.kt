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

    /**
     * Conservative WebP bytes per pixel at [QUALITY_FLOOR] for photo content.
     * Measured on a 16 MP camera JPEG: q40 output is ~0.03–0.05 B/px. Starting
     * at the smallest rung that can conceivably fit avoids decoding and
     * encoding multi-megapixel bitmaps that cannot reach a 100 KB target.
     */
    private const val FLOOR_BYTES_PER_PIXEL = 0.045

    /**
     * Ladder entries that make sense for an image with this max dimension,
     * largest (original) first: stop at the first rung that hits the target.
     * [startDim] skips rungs above the size that could fit the target.
     */
    fun dimensionsFor(maxDim: Int, startDim: Int = maxDim): List<Int> {
        if (maxDim <= 0) return emptyList()
        val start = startDim.coerceIn(1, maxDim)
        return listOf(start) + DIMENSION_LADDER.filter { it < start }
    }

    /**
     * Longest side to start the ladder at, estimated from the target size.
     * Encoding the original 4624 px original first made a 100 KB batch spend
     * ~55 s per photo (measured on device) before reaching a usable rung.
     */
    fun firstDimensionFor(width: Int, height: Int, targetBytes: Long): Int {
        val longest = maxOf(width, height)
        if (longest <= 0 || width <= 0 || height <= 0) return 1
        val pixels = width.toLong() * height.toLong()
        val budgetPx = (targetBytes / FLOOR_BYTES_PER_PIXEL).toLong()
        if (budgetPx >= pixels) return longest
        val ratio = kotlin.math.sqrt(budgetPx.toDouble() / pixels)
        return (longest * ratio).toInt().coerceIn(1, longest)
    }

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

    /**
     * Photos are independent, so a batch can encode several at once. Encoding
     * itself is CPU-bound (decode → scale → WebP), so more workers than free
     * cores only fights for the same cycles and memory. Low-RAM devices stay
     * serial to avoid the bitmap/OOM spike.
     */
    fun parallelWorkers(cores: Int, lowRam: Boolean = false): Int = when {
        lowRam -> 1
        cores <= 2 -> 1
        cores <= 4 -> 2
        else -> 3
    }
}
