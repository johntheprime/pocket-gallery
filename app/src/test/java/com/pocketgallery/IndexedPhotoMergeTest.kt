package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.mergeIndexedPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** A re-queried boundary row must not be reported as "updated 1" on every sync. */
class IndexedPhotoMergeTest {

    private fun photo() = PhotoEntity(
        id = 7,
        bucketId = "camera",
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        displayName = "IMG_0007.webp",
        mime = "image/webp",
        isVideo = false,
        width = 1200,
        height = 900,
        sizeBytes = 90_000,
        dateTakenMs = 1_700_000_000_000,
        dateModifiedMs = 1_700_000_500_000,
        styleTag = "HEAVY_TEXT",
        ocrStatus = "DONE",
        archived = true,
        compressedAtMs = 1_700_000_500_000,
        originalSizeBytes = 8_000_000,
        originalDateTakenMs = 1_700_000_000_000,
        originalRelativePath = "DCIM/Camera/",
        originalBackupId = 99,
        originalBackupSizeBytes = 8_000_000,
        originalBackupName = "pg-original-7-1700000000000.jpg",
    )

    @Test
    fun `compressed boundary row with rewritten DATE_TAKEN is a no-op`() {
        val old = photo()
        val fresh = old.copy(
            dateTakenMs = 1_900_000_000_000, // MediaProvider reset it on overwrite
            originalDateTakenMs = null, // Row.toEntity() never sets the baseline
        )

        assertNull(mergeIndexedPhoto(old, fresh))
    }

    @Test
    fun `one second DATE_MODIFIED skew on a compressed row is a no-op`() {
        val old = photo()
        val fresh = old.copy(
            dateModifiedMs = old.dateModifiedMs - 1_000,
            dateTakenMs = 1_900_000_000_000,
        )

        assertNull(mergeIndexedPhoto(old, fresh))
        assertEquals(
            old.dateModifiedMs,
            com.pocketgallery.data.media.normalizedFresh(old, fresh).dateModifiedMs,
        )
    }

    @Test
    fun `unchanged uncompressed row is a no-op`() {
        val old = photo().copy(compressedAtMs = null, originalDateTakenMs = null)
        assertNull(mergeIndexedPhoto(old, old.copy()))
    }

    @Test
    fun `original album row keeps the capture date when MediaStore drifts`() {
        val old = photo().copy(
            id = 99,
            compressedAtMs = null,
            originalSizeBytes = null,
            originalDateTakenMs = null,
            originalBackupId = null,
            originalBackupSizeBytes = null,
            originalBackupName = null,
            backupOfPhotoId = 7,
            relativePath = "Pictures/PocketGallery_Originals/",
            dateTakenMs = 1_700_000_000_000,
        )
        val drifted = old.copy(dateTakenMs = 1_900_000_000_000) // publish time

        // Date drift alone must not rewrite the row (or group it under the
        // compression day), and it must not invent compression metadata.
        assertNull(mergeIndexedPhoto(old, drifted))
        val merged = mergeIndexedPhoto(old, drifted.copy(displayName = "pg-original-7-new.jpg"))
        assertNotNull(merged)
        assertEquals(old.dateTakenMs, merged!!.dateTakenMs)
        assertNull(merged.compressedAtMs)
        assertNull(merged.originalDateTakenMs)
        assertEquals(old.backupOfPhotoId, merged.backupOfPhotoId)
    }

    @Test
    fun `real metadata change is persisted with user state intact`() {
        val old = photo()
        val merged = mergeIndexedPhoto(old, old.copy(displayName = "IMG_0007_NEW.webp"))

        assertNotNull(merged)
        assertEquals("IMG_0007_NEW.webp", merged!!.displayName)
        assertEquals(old.styleTag, merged.styleTag)
        assertEquals(old.ocrStatus, merged.ocrStatus)
        assertEquals(old.archived, merged.archived)
        assertEquals(old.originalRelativePath, merged.originalRelativePath)
        assertEquals(old.originalBackupId, merged.originalBackupId)
        assertEquals(old.originalBackupName, merged.originalBackupName)
        assertEquals(old.dateTakenMs, merged.dateTakenMs)
    }

    @Test
    fun `archive folder move does not look like a file edit`() {
        val old = photo()
        val moved = old.copy(
            relativePath = "DCIM/archived/",
            bucketId = "archived",
            bucketName = "archived",
            dateModifiedMs = old.dateModifiedMs + 5_000,
        )
        val normalized = com.pocketgallery.data.media.normalizedArchiveMove(old, moved)

        assertEquals(old.dateModifiedMs, normalized.dateModifiedMs)
        assertEquals("DCIM/archived/", normalized.relativePath)
        // The folder change is still persisted, but with the old date it is a
        // metadata-only update, so the indexer keeps the OCR text.
        val merged = mergeIndexedPhoto(old, normalized)
        assertNotNull(merged)
        assertEquals(old.originalRelativePath, merged!!.originalRelativePath)
        assertEquals(old.archived, merged.archived)
    }

    @Test
    fun `file change is persisted`() {
        val old = photo()
        val merged = mergeIndexedPhoto(old, old.copy(sizeBytes = 70_000))

        assertNotNull(merged)
        assertEquals(70_000L, merged!!.sizeBytes)
    }
}
