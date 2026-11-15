package com.pocketgallery.ui.gallery

import com.pocketgallery.data.db.entity.PhotoEntity

/**
 * Worst-case space estimate for a batch compression: every image is targeted
 * at [targetKb], so the ceiling is count × target. Compression stops at the
 * first rung meeting the target and may keep more detail (larger file).
 */
data class CompressEstimate(
    val count: Int,
    val currentBytes: Long,
    val targetKb: Int,
) {
    val targetCeilingBytes: Long get() = count.toLong() * targetKb.coerceAtLeast(20) * 1024L
    val expectedSavingBytes: Long get() = (currentBytes - targetCeilingBytes).coerceAtLeast(0)
}

object CompressEstimator {

    fun of(photos: List<PhotoEntity>, targetKb: Int): CompressEstimate {
        val images = photos.filterNot { it.isVideo }
        return CompressEstimate(
            count = images.size,
            currentBytes = images.sumOf { it.sizeBytes },
            targetKb = targetKb,
        )
    }
}
