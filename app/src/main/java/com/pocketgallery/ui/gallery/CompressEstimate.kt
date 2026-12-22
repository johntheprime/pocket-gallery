package com.pocketgallery.ui.gallery

import com.pocketgallery.data.db.entity.PhotoEntity

/**
 * Worst-case space estimate for a batch compression: every image is targeted
 * at [targetKb], so the ceiling is count × target. Compression stops at the
 * first rung meeting the target and may keep more detail (larger file).
 *
 * Keeping an original in the originals album does not free space immediately:
 * the bytes merely move to a visible album. [expectedSavingBytes] is the gain
 * *after* the user discards those copies; [immediateSavingBytes] is zero while
 * they are kept.
 */
data class CompressEstimate(
    val count: Int,
    val currentBytes: Long,
    val targetKb: Int,
) {
    val targetCeilingBytes: Long get() = count.toLong() * targetKb.coerceAtLeast(20) * 1024L
    val expectedSavingBytes: Long get() = (currentBytes - targetCeilingBytes).coerceAtLeast(0)

    fun immediateSavingBytes(discardOriginal: Boolean): Long =
        if (discardOriginal) expectedSavingBytes else 0L
}

object CompressEstimator {

    fun of(photos: List<PhotoEntity>, targetKb: Int): CompressEstimate {
        // Only uncompressed images above the target are candidates; already
        // compressed photos and photos under target are skipped.
        val images = photos.filterNot { it.isVideo }
            .filter { it.compressedAtMs == null && it.sizeBytes > targetKb * 1024L }
        return CompressEstimate(
            count = images.size,
            currentBytes = images.sumOf { it.sizeBytes },
            targetKb = targetKb,
        )
    }
}
