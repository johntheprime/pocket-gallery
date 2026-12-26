package com.pocketgallery.data.compress

/**
 * Last calculated default-batch summary for the Compress hub. Persisted so the
 * page opens with real figures immediately instead of a blank loading card; a
 * fresh calculation always replaces these numbers in place.
 *
 * Only the default (recommended text threshold, all months/folders) batch is
 * cached, and [matchesConfig] guards against stale figures after the target
 * size or recommended text threshold changed in Settings.
 */
data class CompressHubSummary(
    val targetKb: Int,
    val minChars: Int,
    val candidateCount: Int,
    val matchedCount: Int,
    val matchedBytes: Long,
    val calculatedAtMs: Long = 0L,
) {
    fun matchesConfig(targetKb: Int, minChars: Int): Boolean =
        this.targetKb == targetKb && this.minChars == minChars

    /** Compact, versioned pipe-delimited payload for DataStore. */
    fun encode(): String = listOf(
        VERSION,
        targetKb,
        minChars,
        candidateCount,
        matchedCount,
        matchedBytes,
        calculatedAtMs,
    ).joinToString("|")

    companion object {
        const val VERSION = 1

        fun decode(raw: String?): CompressHubSummary? {
            if (raw.isNullOrBlank()) return null
            val parts = raw.split('|')
            if (parts.size != 7 || parts[0] != VERSION.toString()) return null
            val targetKb = parts[1].toIntOrNull() ?: return null
            val minChars = parts[2].toIntOrNull() ?: return null
            val candidateCount = parts[3].toIntOrNull() ?: return null
            val matchedCount = parts[4].toIntOrNull() ?: return null
            val matchedBytes = parts[5].toLongOrNull() ?: return null
            val calculatedAtMs = parts[6].toLongOrNull() ?: return null
            if (targetKb < 20 || minChars < 0 || candidateCount < 0 ||
                matchedCount < 0 || matchedBytes < 0 || matchedCount > candidateCount
            ) return null
            return CompressHubSummary(
                targetKb = targetKb,
                minChars = minChars,
                candidateCount = candidateCount,
                matchedCount = matchedCount,
                matchedBytes = matchedBytes,
                calculatedAtMs = calculatedAtMs,
            )
        }
    }
}
