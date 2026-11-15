package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.gallery.MonthSections
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MonthSectionsTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun photo(id: Long, dateTakenMs: Long) = PhotoEntity(
        id = id,
        bucketId = "1",
        bucketName = "Camera",
        relativePath = "DCIM/Camera",
        displayName = "img$id.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 100,
        height = 100,
        sizeBytes = 1,
        dateTakenMs = dateTakenMs,
        dateModifiedMs = dateTakenMs,
    )

    // 2026-10-31 23:00 +08 → still October in Shanghai
    private val oct31 = 1793458800000L
    // 2026-11-01 00:30 +08 → November
    private val nov1 = 1793464200000L
    // 2025-11-01 12:00 +08 → previous year, same month number as nov1
    private val nov1PrevYear = 1761969600000L

    @Test
    fun `consecutive photos collapse into month buckets`() {
        val sections = MonthSections.group(
            listOf(photo(1, nov1), photo(2, nov1 - 1), photo(3, oct31)),
            zone,
        )
        assertEquals(2, sections.size)
        assertEquals(2026 to 11, sections[0].year to sections[0].month)
        assertEquals(listOf(1L, 2L), sections[0].photos.map { it.id })
        assertEquals(2026 to 10, sections[1].year to sections[1].month)
        assertEquals(listOf(3L), sections[1].photos.map { it.id })
        // Only the first month of a year gets a standalone year header.
        assertTrue(sections[0].firstOfYear)
        assertFalse(sections[1].firstOfYear)
    }

    @Test
    fun `same month across years stays separate`() {
        val sections = MonthSections.group(
            listOf(photo(1, nov1), photo(2, nov1PrevYear)),
            zone,
        )
        assertEquals(2, sections.size)
        assertEquals(2026, sections[0].year)
        assertEquals(2025, sections[1].year)
        assertTrue(sections[0].firstOfYear)
        assertTrue(sections[1].firstOfYear)
    }

    @Test
    fun `empty and single inputs`() {
        assertEquals(0, MonthSections.group(emptyList(), zone).size)
        val single = MonthSections.group(listOf(photo(1, nov1)), zone)
        assertEquals(1, single.size)
        assertEquals(1, single[0].photos.size)
        assertTrue(single[0].firstOfYear)
    }

    @Test
    fun `label uses the locale pattern`() {
        val section = MonthSections.group(listOf(photo(1, nov1)), zone)[0]
        assertEquals("2026年11月", section.label("%1\$d年%2\$d月"))
        assertEquals("11/2026", section.label("%2\$d/%1\$d"))
    }
}
