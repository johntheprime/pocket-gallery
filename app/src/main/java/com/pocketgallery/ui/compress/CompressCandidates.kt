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
 * photos or narrows/extends the batch by month, folder or character count.
 * Pure so the threshold and eligibility stay unit-tested.
 */
object CompressCandidates {

    /**
     * Suggested default: at least 100 recognized characters. That catches
     * screenshots, notes, receipts and documents with real copy while leaving
     * photos with a stray sign or caption out of the default batch.
     */
    const val DEFAULT_MIN_CHARS = 100

    /** Character-count choices offered in the Compress hub. */
    val CHAR_CHOICES = listOf(20, 50, 100, 200, 500)

    fun isTextHeavy(stats: TextStats?, minChars: Int = DEFAULT_MIN_CHARS): Boolean =
        stats != null && stats.charCount >= minChars.coerceAtLeast(1)

    /** Images still uncompressed and larger than the target size. */
    fun eligible(photos: List<PhotoEntity>, targetKb: Int): List<PhotoEntity> {
        val targetBytes = targetKb.coerceAtLeast(20).toLong() * 1024L
        return photos.filterNot { it.isVideo }
            .filter { it.compressedAtMs == null && it.sizeBytes > targetBytes }
    }

    /** Eligible photos whose OCR text reaches the chosen character threshold. */
    fun recommended(
        photos: List<PhotoEntity>,
        targetKb: Int,
        stats: Map<Long, TextStats>,
        minChars: Int = DEFAULT_MIN_CHARS,
    ): List<PhotoEntity> =
        eligible(photos, targetKb).filter { isTextHeavy(stats[it.id], minChars) }
}
