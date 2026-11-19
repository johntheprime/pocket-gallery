package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.preserveCompressionMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The indexer must not let MediaStore's rewritten DATE_TAKEN leak into a compressed row. */
class PreserveCompressionMetadataTest {

    private fun photo() = PhotoEntity(
        id = 7,
        bucketId = "camera",
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_0007.jpg",
        mime = "image/webp",
        isVideo = false,
        width = 1200,
        height = 900,
        sizeBytes = 90_000,
        dateTakenMs = 1_700_000_000_000,
        dateModifiedMs = 1_700_000_500_000,
        compressedAtMs = 1_700_000_500_000,
        originalSizeBytes = 8_000_000,
        originalDateTakenMs = 1_700_000_000_000,
    )

    @Test
    fun `compressed row keeps its original capture date on a metadata-only sync`() {
        val old = photo()
        val fresh = old.copy(
            dateTakenMs = 1_900_000_000_000, // MediaProvider rewrote DATE_TAKEN
            originalDateTakenMs = null, // Row.toEntity() never sets the baseline
        )

        val merged = preserveCompressionMetadata(old, fresh)

        assertEquals(1_700_000_000_000L, merged.dateTakenMs)
        assertEquals(1_700_000_000_000L, merged.originalDateTakenMs)
        assertEquals(old.compressedAtMs, merged.compressedAtMs)
        assertEquals(old.originalSizeBytes, merged.originalSizeBytes)
    }

    @Test
    fun `a second compression keeps the first capture date baseline`() {
        val old = photo().copy(originalDateTakenMs = 1_600_000_000_000)
        val fresh = old.copy(dateTakenMs = 1_900_000_000_000, originalDateTakenMs = null)

        val merged = preserveCompressionMetadata(old, fresh)

        assertEquals(1_600_000_000_000L, merged.dateTakenMs)
        assertEquals(1_600_000_000_000L, merged.originalDateTakenMs)
    }

    @Test
    fun `uncompressed rows are left exactly as MediaStore reports them`() {
        val old = photo().copy(compressedAtMs = null, originalSizeBytes = null, originalDateTakenMs = null)
        val fresh = old.copy(dateTakenMs = 1_900_000_000_000)

        val merged = preserveCompressionMetadata(old, fresh)

        assertEquals(1_900_000_000_000L, merged.dateTakenMs)
        assertNull(merged.originalDateTakenMs)
    }
}
