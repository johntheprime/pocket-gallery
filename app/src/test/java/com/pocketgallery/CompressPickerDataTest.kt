package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.compress.CompressGroups
import com.pocketgallery.ui.compress.CompressPickerData
import com.pocketgallery.ui.compress.FolderSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
        assertEquals(3, years[0].photoCount)
        assertEquals(1, years[1].photoCount)
    }

    @Test
    fun `shortMonthLabel follows the requested locale`() {
        assertEquals("Dec", CompressPickerData.shortMonthLabel(12, Locale.ENGLISH))
        assertEquals("12月", CompressPickerData.shortMonthLabel(12, Locale.CHINESE))
    }

    @Test
    fun `toggleYear selects and clears every month of that year`() {
        val groups = CompressGroups.byMonth(
            listOf(
                photo(1, ms(2026, 12, 1)),
                photo(2, ms(2026, 3, 1)),
                photo(3, ms(2025, 11, 1)),
            ),
            utc,
        )
        val years = CompressPickerData.monthsByYear(groups)
        val y2026 = years[0].groups
        val keys2026 = y2026.map { it.key }.toSet()
        val key2025 = years[1].groups[0].key

        assertFalse(CompressPickerData.isYearSelected(emptySet(), y2026))
        val partly = setOf(y2026[0].key)
        assertFalse(CompressPickerData.isYearSelected(partly, y2026))

        val selected = CompressPickerData.toggleYear(partly, y2026)
        assertEquals(keys2026, selected)
        assertTrue(CompressPickerData.isYearSelected(selected, y2026))

        val withOther = selected + key2025
        val cleared = CompressPickerData.toggleYear(withOther, y2026)
        assertEquals(setOf(key2025), cleared)
        assertFalse(CompressPickerData.isYearSelected(cleared, y2026))
    }

    @Test
    fun `sortFolders orders by count then name, or by name`() {
        val groups = CompressGroups.byFolder(
            listOf(
                photo(1, ms(2026, 12, 1), bucket = "Camera", path = "DCIM/Camera/"),
                photo(2, ms(2026, 12, 1), bucket = "Screenshots", path = "Pictures/Screenshots/"),
                photo(3, ms(2026, 12, 1), bucket = "Screenshots", path = "Pictures/Screenshots/"),
                photo(4, ms(2026, 12, 1), bucket = "Downloads", path = "Download/"),
                photo(5, ms(2026, 12, 1), bucket = "Downloads", path = "Download/"),
                photo(6, ms(2026, 12, 1), bucket = "Downloads", path = "Download/"),
            ),
        )

        val byCount = CompressPickerData.sortFolders(groups, FolderSort.COUNT)
        assertEquals(listOf("Downloads", "Screenshots", "Camera"), byCount.map { it.folder })
        assertEquals(listOf(3, 2, 1), byCount.map { it.photos.size })

        val byName = CompressPickerData.sortFolders(groups, FolderSort.NAME)
        assertEquals(listOf("Camera", "Downloads", "Screenshots"), byName.map { it.folder })
    }
}
