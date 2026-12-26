package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.compress.CompressGroups
import com.pocketgallery.ui.compress.CompressPickerData
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class CompressPickerDataTest {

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
        sizeBytes = 500 * 1024,
        dateTakenMs = timeMs,
        dateModifiedMs = timeMs,
    )

    private fun ms(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day).atStartOfDay(utc).toInstant().toEpochMilli()

    @Test
    fun `monthsByYear preserves newest-first order within each year`() {
        val groups = CompressGroups.byMonth(
            listOf(
                photo(1, ms(2026, 12, 5)),
                photo(2, ms(2026, 3, 1)),
                photo(3, ms(2025, 11, 2)),
                photo(4, ms(2026, 12, 1)),
            ),
            utc,
        )

        val years = CompressPickerData.monthsByYear(groups)

        assertEquals(listOf(2026, 2025), years.map { it.year })
        assertEquals(listOf(12, 3), years[0].groups.map { it.month })
        assertEquals(listOf(11), years[1].groups.map { it.month })
        assertEquals(listOf(1L, 4L), years[0].groups[0].photos.map { it.id })
    }

    @Test
    fun `shortMonthLabel follows the requested locale`() {
        assertEquals("Dec", CompressPickerData.shortMonthLabel(12, Locale.ENGLISH))
        assertEquals("12月", CompressPickerData.shortMonthLabel(12, Locale.CHINESE))
    }

    @Test
    fun `folder search matches name or path and select all is additive`() {
        val groups = CompressGroups.byFolder(
            listOf(
                photo(1, ms(2026, 12, 1), bucket = "Camera", path = "DCIM/Camera/"),
                photo(2, ms(2026, 12, 1), bucket = "Screenshots", path = "Pictures/Screenshots/"),
                photo(3, ms(2026, 12, 1), bucket = "Camera", path = "Download/Camera/"),
            ),
        )
        val dcimCamera = CompressGroups.folderKey(
            photo(1, ms(2026, 12, 1), bucket = "Camera", path = "DCIM/Camera/"),
        )
        val screenshots = CompressGroups.folderKey(
            photo(2, ms(2026, 12, 1), bucket = "Screenshots", path = "Pictures/Screenshots/"),
        )

        val byPath = CompressPickerData.filterFolders(groups, "download")
        assertEquals(1, byPath.size)
        assertEquals("Download/Camera", byPath[0].path)

        val byName = CompressPickerData.filterFolders(groups, "camera")
        assertEquals(2, byName.size)
        assertEquals(groups, CompressPickerData.filterFolders(groups, "  "))

        assertEquals(
            setOf(screenshots, dcimCamera, byPath[0].key),
            CompressPickerData.selectAllFolders(byName, setOf(screenshots)),
        )
    }
}
