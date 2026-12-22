package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.gallery.CompressEstimator
import org.junit.Assert.assertEquals
import org.junit.Test

class CompressEstimateTest {

    private fun photo(id: Long, kb: Long, video: Boolean = false) = PhotoEntity(
        id = id,
        bucketId = "b",
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        displayName = "$id.jpg",
        mime = if (video) "video/mp4" else "image/jpeg",
        isVideo = video,
        width = 100,
        height = 100,
        sizeBytes = kb * 1024,
        dateTakenMs = 0,
        dateModifiedMs = 0,
    )

    @Test
    fun `estimate sums images and excludes videos`() {
        val estimate = CompressEstimator.of(
            listOf(
                photo(1, 2_000),
                photo(2, 1_000),
                photo(3, 5_000, video = true),
            ),
            targetKb = 100,
        )
        assertEquals(2, estimate.count)
        assertEquals(3_000L * 1024, estimate.currentBytes)
        assertEquals(200L * 1024, estimate.targetCeilingBytes)
        assertEquals(2_800L * 1024, estimate.expectedSavingBytes)
        // Keeping the originals in their album moves bytes, it does not free them.
        assertEquals(0L, estimate.immediateSavingBytes(discardOriginal = false))
        assertEquals(2_800L * 1024, estimate.immediateSavingBytes(discardOriginal = true))
    }

    @Test
    fun `only uncompressed images above target are candidates`() {
        val small = photo(1, 50)
        val compressed = photo(2, 2_000).copy(compressedAtMs = 1L, originalSizeBytes = 2_000L * 1024)
        val eligible = photo(3, 2_000)
        val estimate = CompressEstimator.of(listOf(small, compressed, eligible), targetKb = 100)
        assertEquals(1, estimate.count)
        assertEquals(2_000L * 1024, estimate.currentBytes)
        assertEquals(100L * 1024, estimate.targetCeilingBytes)
        assertEquals(1_900L * 1024, estimate.expectedSavingBytes)
    }

    @Test
    fun `saving is zero when already under target`() {
        val estimate = CompressEstimator.of(listOf(photo(1, 50)), targetKb = 100)
        assertEquals(0L, estimate.expectedSavingBytes)
    }
}
