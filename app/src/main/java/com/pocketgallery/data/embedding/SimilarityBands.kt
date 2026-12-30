package com.pocketgallery.data.embedding

/**
 * Buckets scored items into fixed confidence bands (10% by default) for the
 * grouped "Find similar" grid. Pure and framework-free so the grouping and the
 * fold rule are unit-testable.
 *
 * Band [startPercent] is inclusive, [endPercent] exclusive: a score of exactly
 * 0.80 belongs to 80–90%, a score of 0.7999 to 70–80%. The 100% score folds
 * into the top band so there is always exactly one band per decile.
 */
object SimilarityBands {

    const val STEP_PERCENT = 10

    private const val MAX_BUCKET_START = 100 - STEP_PERCENT

    data class Entry<T>(val item: T, val score: Float)

    data class Band<T>(
        val startPercent: Int,
        val endPercent: Int,
        val entries: List<Entry<T>>,
    ) {
        val count: Int get() = entries.size
        /** "80–90" without the percent sign (the UI adds it once). */
        val label: String get() = "$startPercent–$endPercent"
    }

    /**
     * Whole-percent score displayed on thumbnail badges. Uses the exact same
     * floor truncation as [bandStart] so a photo in the 70–80% band (e.g.
     * 0.7999) never shows an inconsistent "80%" label.
     */
    fun displayPercent(score: Float): Int =
        if (score.isFinite()) (score.coerceIn(0f, 1f) * 100f).toInt().coerceIn(0, 100) else 0

    /** Decile floor of a cosine, clamped so 1.0 still yields a 90–100 band. */
    fun bandStart(score: Float): Int {
        val percent = displayPercent(score)
        return (percent / STEP_PERCENT * STEP_PERCENT).coerceIn(0, MAX_BUCKET_START)
    }

    /**
     * Groups [entries] by descending band, preserving the caller's order inside
     * each band (callers pass score-descending results). Non-finite scores are
     * dropped; a score of 0 or below lands in the 0–10% band.
     */
    fun <T> group(entries: List<Entry<T>>): List<Band<T>> =
        entries
            .filter { it.score.isFinite() && it.score > 0f }
            .groupBy { bandStart(it.score) }
            .entries
            .sortedByDescending { it.key }
            .map { (start, items) ->
                Band(start, start + STEP_PERCENT, items)
            }

    /**
     * Bands entirely below the user's default confidence are folded on first
     * display. A band that straddles the threshold (80–90% with an 83% default)
     * stays open: some of its members are above it.
     */
    fun isFolded(band: Band<*>, thresholdPercent: Int): Boolean =
        band.endPercent <= thresholdPercent.coerceIn(0, 100)
}
