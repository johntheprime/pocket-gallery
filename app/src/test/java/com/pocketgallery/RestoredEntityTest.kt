package com.pocketgallery

import com.pocketgallery.data.compress.restoredEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RestoredEntityTest {

    private fun compressed() = PhotoEntity(
        id = 42,
        bucketId = "camera",
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_0042.jpg",
        mime = "image/webp",
        isVideo = false,
        width = 1200,
        height = 900,
        sizeBytes = 90_000,
        dateTakenMs = 1_900_000_000_000, // MediaProvider drifted it during compression
        dateModifiedMs = 1_700_000_500_000,
        styleTag = "HEAVY_TEXT",
        ocrStatus = "DONE",
        archived = true,
        originalRelativePath = "DCIM/Old/",
        compressedAtMs = 1_700_000_500_000,
        originalSizeBytes = 8_000_000,
        originalDateTakenMs = 1_700_000_000_000,
        originalBackupId = 99,
        originalBackupSizeBytes = 8_000_000,
        originalBackupName = "pg-original-42-1700000000000.jpg",
    )

    private fun backup() = PhotoEntity(
        id = 99,
        bucketId = "originals",
        bucketName = "PocketGallery Originals",
        relativePath = "Pictures/PocketGallery_Originals/",
        displayName = "pg-original-42-1700000000000.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 4624,
        height = 3472,
        sizeBytes = 8_000_000,
        dateTakenMs = 1_700_000_000_000,
        dateModifiedMs = 1_700_000_000_000,
    )

    @Test
    fun `restore takes dimensions and mime from the original copy`() {
        val fresh = compressed().copy(
            mime = "image/webp",
            width = 1200,
            height = 900,
            dateTakenMs = 1_900_000_000_000,
        )
        val merged = restoredEntity(compressed(), backup(), fresh, writtenBytes = 8_000_000)

        assertEquals(4624, merged.width)
        assertEquals(3472, merged.height)
        assertEquals("image/jpeg", merged.mime)
        assertEquals(8_000_000L, merged.sizeBytes)
    }

    @Test
    fun `restore keeps user state and clears the compression and backup links`() {
        val merged = restoredEntity(compressed(), backup(), compressed(), writtenBytes = 8_000_000)

        assertEquals("HEAVY_TEXT", merged.styleTag)
        assertEquals("DONE", merged.ocrStatus)
        assertEquals(true, merged.archived)
        assertEquals("DCIM/Old/", merged.originalRelativePath)
        assertEquals(1_700_000_000_000L, merged.dateTakenMs)
        assertNull(merged.compressedAtMs)
        assertNull(merged.originalSizeBytes)
        assertNull(merged.originalDateTakenMs)
        assertNull(merged.originalBackupId)
        assertNull(merged.originalBackupSizeBytes)
        assertNull(merged.originalBackupName)
        assertNull(merged.backupOfPhotoId)
    }
}
