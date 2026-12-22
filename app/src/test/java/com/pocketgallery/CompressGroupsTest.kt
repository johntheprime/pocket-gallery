package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.compress.CompressGroups
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class CompressGroupsTest {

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
        java.time.LocalDate.of(year, month, day)
            .atStartOfDay(ZoneId.of("UTC"))
            .toInstant()
            .toEpochMilli()

    @Test
    fun `months are newest first and keep every photo`() {
        val photos = listOf(
            photo(1, ms(2025, 11, 3)),
            photo(2, ms(2026, 12, 1)),
            photo(3, ms(2025, 11, 20)),
            photo(4, ms(2026, 1, 5)),
        )
        val groups = CompressGroups.byMonth(photos, ZoneId.of("UTC"))
        assertEquals(listOf("month-2026-12", "month-2026-01", "month-2025-11"), groups.map { it.key })
        assertEquals(listOf(2L), groups[0].photos.map { it.id })
        assertEquals(listOf(3L, 1L), groups[2].photos.map { it.id })
        assertEquals(2025, groups[2].year)
        assertEquals(11, groups[2].month)
    }

    @Test
    fun `folders separate same-name buckets by path and sort by name`() {
        val photos = listOf(
            photo(1, 1L, bucket = "Screenshots", path = "Pictures/Screenshots/"),
            photo(2, 2L, bucket = "Camera", path = "DCIM/Camera/"),
            photo(3, 3L, bucket = "Screenshots", path = "DCIM/Screenshots/"),
            photo(4, 4L, bucket = "Camera", path = "DCIM/Camera/"),
        )
        val groups = CompressGroups.byFolder(photos)
        assertEquals(listOf("Camera", "Screenshots", "Screenshots"), groups.map { it.folder })
        assertEquals(listOf(2L, 4L), groups[0].photos.map { it.id })
        assertEquals("DCIM/Camera", groups[0].path)
        assertEquals(listOf("DCIM/Screenshots", "Pictures/Screenshots"), groups.drop(1).map { it.path })
    }

    @Test
    fun `empty input yields no groups`() {
        assertEquals(emptyList<Any>(), CompressGroups.byMonth(emptyList()))
        assertEquals(emptyList<Any>(), CompressGroups.byFolder(emptyList()))
    }
}
