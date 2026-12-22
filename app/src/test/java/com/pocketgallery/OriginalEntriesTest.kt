package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.originals.OriginalEntry
import com.pocketgallery.ui.originals.OriginalGrouping
import com.pocketgallery.ui.originals.OriginalGroups
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalEntriesTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun ms(year: Int, month: Int, day: Int): Long =
        ZonedDateTime.of(year, month, day, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun photo(
        id: Long,
        taken: Long = 0,
        bucket: String = "Camera",
        path: String = "DCIM/Camera/",
        backupOf: Long? = null,
        compressedAt: Long? = null,
        originalBackupId: Long? = null,
        sizeBytes: Long = 1000,
    ) = PhotoEntity(
        id = id,
        bucketId = bucket,
        bucketName = bucket,
        relativePath = path,
        displayName = "$id.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 100,
        height = 100,
        sizeBytes = sizeBytes,
        dateTakenMs = taken,
        dateModifiedMs = taken,
        compressedAtMs = compressedAt,
        originalBackupId = originalBackupId,
        backupOfPhotoId = backupOf,
    )

    @Test
    fun `restorable requires a linked still-compressed target`() {
        val backup = photo(10, backupOf = 1, bucket = "PocketGallery Originals")
        val target = photo(1, compressedAt = 500, originalBackupId = 10, bucket = "Screenshots")
        val ok = OriginalEntry(backup, target)
        assertTrue(ok.restorable)
        assertEquals("Screenshots", ok.folder)
        assertEquals("DCIM/Camera", ok.folderPath)
        assertEquals("1.jpg", ok.displayName)

        assertFalse(OriginalEntry(backup, target.copy(compressedAtMs = null)).restorable)
        assertFalse(OriginalEntry(backup, target.copy(originalBackupId = 99)).restorable)
        assertFalse(OriginalEntry(backup, target.copy(id = 2)).restorable)
        assertFalse(OriginalEntry(backup, null).restorable)
    }

    @Test
    fun `folder falls back to the backup bucket when target is missing`() {
        val backup = photo(10, backupOf = 1, bucket = "PocketGallery Originals")
        val entry = OriginalEntry(backup, null)
        assertEquals("PocketGallery Originals", entry.folder)
    }

    @Test
    fun `groups by month year and folder with stable order`() {
        val oct2025 = photo(10, taken = ms(2025, 10, 5), backupOf = 1, sizeBytes = 100)
        val nov2025a = photo(11, taken = ms(2025, 11, 1), backupOf = 2, sizeBytes = 200)
        val nov2025b = photo(12, taken = ms(2025, 11, 20), backupOf = 3, sizeBytes = 300)
        val targetA = photo(1, bucket = "Screenshots", path = "Pictures/Screenshots/")
        val targetB = photo(2, bucket = "WeChat", path = "Pictures/WeChat/")
        val targetC = photo(3, bucket = "Camera", path = "DCIM/Camera/")
        val entries = listOf(
            OriginalEntry(oct2025, targetA),
            OriginalEntry(nov2025a, targetB),
            OriginalEntry(nov2025b, targetC),
        )

        val months = OriginalGroups.group(entries, OriginalGrouping.MONTH, zone)
        assertEquals(listOf(2025 to 11, 2025 to 10), months.map { it.year to it.month })
        assertEquals(listOf(12L, 11L), months[0].ids)
        assertEquals(listOf(10L), months[1].ids)

        val years = OriginalGroups.group(entries, OriginalGrouping.YEAR, zone)
        assertEquals(listOf(2025), years.map { it.year })
        assertEquals(listOf(12L, 11L, 10L), years[0].ids)

        val folders = OriginalGroups.group(entries, OriginalGrouping.FOLDER, zone)
        assertEquals(listOf("Camera", "Screenshots", "WeChat"), folders.map { it.folder })
        assertEquals(listOf(12L), folders[0].ids)
        assertEquals(300L, folders[0].bytes)

        assertTrue(OriginalGroups.group(emptyList(), OriginalGrouping.MONTH, zone).isEmpty())
    }
}
