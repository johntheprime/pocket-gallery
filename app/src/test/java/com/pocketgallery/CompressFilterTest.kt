package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.compress.CompressBatch
import com.pocketgallery.ui.compress.CompressFilter
import com.pocketgallery.ui.compress.CompressGroups
import com.pocketgallery.ui.compress.TextStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CompressFilterTest {

    private val utc = ZoneId.of("UTC")

    private fun photo(
        id: Long,
        timeMs: Long,
        bucket: String = "Camera",
        path: String = "DCIM/Camera/",
    ) = PhotoEntity(
        id = id,
        bucketId = "b",
        bucketName = bucket,
        relativePath = path,
        displayName = "$id.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 100,
        height = 100,
        sizeBytes = 500L * 1024,
        dateTakenMs = timeMs,
        dateModifiedMs = timeMs,
    )

    private fun ms(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day)
            .atStartOfDay(utc)
            .toInstant()
            .toEpochMilli()

    @Test
    fun `empty filter keeps every eligible photo`() {
        val photos = listOf(photo(1, ms(2026, 12, 1)), photo(2, ms(2026, 11, 1)))
        val stats = mapOf(
            1L to TextStats(2, 500),
            2L to TextStats(0, 0),
        )
        val filter = CompressFilter()
        assertFalse(filter.active)
        assertEquals(
            listOf(1L, 2L),
            CompressBatch.match(photos, stats, filter, utc).map { it.id },
        )
    }

    @Test
    fun `text month and folder conditions intersect`() {
        val dec = ms(2026, 12, 5)
        val nov = ms(2026, 11, 5)
        val photos = listOf(
            photo(1, dec, bucket = "Screenshots", path = "Pictures/Screenshots/"),
            photo(2, dec, bucket = "Camera", path = "DCIM/Camera/"),
            photo(3, nov, bucket = "Screenshots", path = "Pictures/Screenshots/"),
            photo(4, dec, bucket = "Screenshots", path = "DCIM/Screenshots/"),
        )
        val stats = mapOf(
            1L to TextStats(5, 600),
            2L to TextStats(5, 600),
            3L to TextStats(5, 600),
            4L to TextStats(5, 600),
        )
        val decKey = CompressGroups.monthKey(photos[0], utc)
        val screenshotsKey = CompressGroups.folderKey(photos[0])

        val filter = CompressFilter(
            minChars = 100,
            months = setOf(decKey),
            folders = setOf(screenshotsKey),
        )
        assertTrue(filter.active)
        assertEquals(
            listOf(1L),
            CompressBatch.match(photos, stats, filter, utc).map { it.id },
        )
    }

    @Test
    fun `multiple months and folders are alternatives within a dimension`() {
        val dec = ms(2026, 12, 5)
        val nov = ms(2026, 11, 5)
        val photos = listOf(
            photo(1, dec, bucket = "Screenshots", path = "Pictures/Screenshots/"),
            photo(2, dec, bucket = "Camera", path = "DCIM/Camera/"),
            photo(3, nov, bucket = "Camera", path = "DCIM/Camera/"),
            photo(4, nov, bucket = "Downloads", path = "Download/"),
        )
        val stats = mapOf(
            1L to TextStats(5, 600),
            2L to TextStats(5, 600),
            3L to TextStats(5, 600),
            4L to TextStats(5, 600),
        )
        val months = setOf(
            CompressGroups.monthKey(photos[0], utc),
            CompressGroups.monthKey(photos[2], utc),
        )
        val folders = setOf(
            CompressGroups.folderKey(photos[0]),
            CompressGroups.folderKey(photos[1]),
        )
        val filter = CompressFilter(months = months, folders = folders)
        assertEquals(
            listOf(1L, 2L, 3L),
            CompressBatch.match(photos, stats, filter, utc).map { it.id },
        )
    }

    @Test
    fun `text threshold filters out photos below the chosen amount`() {
        val photos = listOf(photo(1, ms(2026, 12, 1)), photo(2, ms(2026, 12, 2)))
        val stats = mapOf(
            1L to TextStats(5, 600),
            2L to TextStats(1, 40),
        )
        assertEquals(
            listOf(1L),
            CompressBatch.match(photos, stats, CompressFilter(minChars = 100), utc).map { it.id },
        )
        assertEquals(
            listOf(1L, 2L),
            CompressBatch.match(photos, stats, CompressFilter(minChars = null), utc).map { it.id },
        )
        assertEquals(
            listOf(1L, 2L),
            CompressBatch.match(photos, stats, CompressFilter(minChars = 20), utc).map { it.id },
        )
    }

    @Test
    fun `toggling months and folders adds and removes keys`() {
        val start = CompressFilter(minChars = 100)
        val withMonth = start.toggleMonth("month-2026-12")
        assertEquals(setOf("month-2026-12"), withMonth.months)
        assertEquals(emptySet<String>(), withMonth.toggleMonth("month-2026-12").months)

        val withFolder = start.toggleFolder("folder-Camera|DCIM/Camera")
        assertEquals(setOf("folder-Camera|DCIM/Camera"), withFolder.folders)
        assertEquals(emptySet<String>(), withFolder.toggleFolder("folder-Camera|DCIM/Camera").folders)
        assertTrue(start.toggleMonth("month-2026-12").active)
        assertFalse(CompressFilter().active)
    }
}
