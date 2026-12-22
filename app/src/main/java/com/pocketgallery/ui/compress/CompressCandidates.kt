package com.pocketgallery.ui.compress

import com.pocketgallery.data.db.entity.PhotoEntity

/** OCR density for one photo; drives the default text-heavy compression batch. */
data class TextStats(
    val lineCount: Int,
    val charCount: Int,
)

/**
 * Picks default compression candidates: photos with enough recognized text to
 * be worth compressing first, unless the user explicitly chooses all eligible
 * photos. Pure so the threshold and eligibility stay unit-tested.
 */
object CompressCandidates {

    /** Minimum recognized lines and characters for a text-heavy photo. */
    const val MIN_TEXT_LINES = 2
    const val MIN_TEXT_CHARS = 16

    fun isTextHeavy(stats: TextStats?): Boolean =
        stats != null &&
            stats.lineCount >= MIN_TEXT_LINES &&
            stats.charCount >= MIN_TEXT_CHARS

    /** Images still uncompressed and larger than the target size. */
    fun eligible(photos: List<PhotoEntity>, targetKb: Int): List<PhotoEntity> {
        val targetBytes = targetKb.coerceAtLeast(20).toLong() * 1024L
        return photos.filterNot { it.isVideo }
            .filter { it.compressedAtMs == null && it.sizeBytes > targetBytes }
    }

    /** Eligible photos whose OCR text density reaches the default threshold. */
    fun recommended(
        photos: List<PhotoEntity>,
        targetKb: Int,
        stats: Map<Long, TextStats>,
    ): List<PhotoEntity> =
        eligible(photos, targetKb).filter { isTextHeavy(stats[it.id]) }
}
