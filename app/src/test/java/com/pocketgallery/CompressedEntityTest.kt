package com.pocketgallery

import com.pocketgallery.data.compress.CompressOutcome
import com.pocketgallery.data.compress.compressedEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompressedEntityTest {

    private fun photo(size: Long = 11_656_288L) = PhotoEntity(
        id = 42,
        bucketId = "camera",
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_0042.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 4624,
        height = 3472,
        sizeBytes = size,
        dateTakenMs = 1_700_000_000_000,
        dateModifiedMs = 1_700_000_001_000,
    )

    private val outcome = CompressOutcome(
        originalBytes = 11_656_288,
        newBytes = 89_776,
        quality = 40,
        width = 1739,
        height = 1306,
        backupPath = "/tmp/backup.jpg",
    )

    @Test
    fun `written size and dimensions win over a stale MediaStore row`() {
        val original = photo()
        // Right after the overwrite MIUI still reports the old values.
        val fresh = photo()

        val merged = compressedEntity(original, fresh, outcome, nowMs = 1_700_000_500_123)

        assertEquals(89_776L, merged.sizeBytes)
        assertEquals(1739, merged.width)
        assertEquals(1306, merged.height)
        // MediaStore DATE_MODIFIED has second precision.
        assertEquals(1_700_000_500_000L, merged.dateModifiedMs)
        assertEquals(1_700_000_500_123L, merged.compressedAtMs)
        assertEquals(11_656_288L, merged.originalSizeBytes)
    }

    @Test
    fun `user and OCR state survives compression`() {
        val original = photo().copy(
            styleTag = "HEAVY_TEXT",
            ocrStatus = "DONE",
            archived = true,
            compressedAtMs = 1_600_000_000_000,
            originalSizeBytes = 12_000_000,
        )

        val merged = compressedEntity(original, photo(), outcome, nowMs = 1_700_000_500_123)

        assertEquals("HEAVY_TEXT", merged.styleTag)
        assertEquals("DONE", merged.ocrStatus)
        assertEquals(true, merged.archived)
        // The first compression's baseline is not overwritten.
        assertEquals(12_000_000L, merged.originalSizeBytes)
        assertEquals(1_700_000_500_123L, merged.compressedAtMs)
    }

    @Test
    fun `uncompressed photo gets the original size as baseline`() {
        val merged = compressedEntity(photo(), photo(), outcome, nowMs = 1_700_000_500_000)

        assertEquals(11_656_288L, merged.originalSizeBytes)
        assertNull(photo().compressedAtMs)
    }
}
