package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.gallery.MonthSections
import java.time.ZoneId
import java.time.ZonedDateTime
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

    @Test
    fun `fast-scroll item index maps to the right month`() {
        // 2026-11 (2 photos), 2026-10 (1), 2025-11 (1).
        val sections = MonthSections.group(
            listOf(photo(1, nov1), photo(2, nov1 - 1), photo(3, oct31), photo(4, nov1PrevYear)),
            zone,
        )
        assertEquals(3, sections.size)
        // Items: year gap(0), header(1), photos(2,3) | header(4), photo(5) |
        // year gap(6), header(7), photo(8).
        assertEquals(2026 to 11, MonthSections.sectionAtItem(sections, 0)!!.let { it.year to it.month })
        assertEquals(2026 to 11, MonthSections.sectionAtItem(sections, 3)!!.let { it.year to it.month })
        assertEquals(2026 to 10, MonthSections.sectionAtItem(sections, 4)!!.let { it.year to it.month })
        assertEquals(2026 to 10, MonthSections.sectionAtItem(sections, 5)!!.let { it.year to it.month })
        assertEquals(2025 to 11, MonthSections.sectionAtItem(sections, 6)!!.let { it.year to it.month })
        assertEquals(2025 to 11, MonthSections.sectionAtItem(sections, 8)!!.let { it.year to it.month })
        // Out-of-range indices clamp.
        assertEquals(2026 to 11, MonthSections.sectionAtItem(sections, -5)!!.let { it.year to it.month })
        assertEquals(2025 to 11, MonthSections.sectionAtItem(sections, 99)!!.let { it.year to it.month })
        assertEquals(null, MonthSections.sectionAtItem(emptyList(), 0))
    }

    // Fixed years keep these tests deterministic: the newest-year rule does
    // not consult the wall clock (B105 year-rollover regression).
    private val dec2026Ms = ZonedDateTime.of(2026, 12, 15, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val nov2026Ms = ZonedDateTime.of(2026, 11, 15, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val jun2025Ms = ZonedDateTime.of(2025, 6, 15, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val jan2027Ms = ZonedDateTime.of(2027, 1, 1, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun `gallery sections omit the year header for the newest gallery year`() {
        // Regression B105: photos up to Dec 2026, viewed on 2027-01-01 —
        // the "2026" header must NOT reappear above "2026年12月" just
        // because the wall clock rolled into 2027.
        val sections = MonthSections.forGallery(
            listOf(photo(1, dec2026Ms), photo(2, jun2025Ms)),
            zone,
        )
        assertEquals(2, sections.size)
        // Newest library year: no standalone year header — the month label
        // below already carries the year.
        assertEquals(2026, sections[0].year)
        assertFalse(sections[0].firstOfYear)
        // Older years keep the standalone year header as history marker.
        assertEquals(2025, sections[1].year)
        assertTrue(sections[1].firstOfYear)
    }

    @Test
    fun `year header returns for the previous year once newer photos exist`() {
        // First 2027 photo above Dec 2026: 2026 becomes history and its
        // year header is meaningful again.
        val sections = MonthSections.forGallery(
            listOf(photo(1, jan2027Ms), photo(2, dec2026Ms)),
            zone,
        )
        assertEquals(2, sections.size)
        assertFalse(sections[0].firstOfYear)
        assertTrue(sections[1].firstOfYear)
    }

    @Test
    fun `gallery sections suppress the header only once for the newest year`() {
        val sections = MonthSections.forGallery(
            listOf(photo(1, dec2026Ms), photo(2, nov2026Ms), photo(3, jun2025Ms)),
            zone,
        )
        assertEquals(3, sections.size)
        assertFalse(sections[0].firstOfYear)
        // Later months of the same year have firstOfYear=false from group().
        assertFalse(sections[1].firstOfYear)
        assertTrue(sections[2].firstOfYear)
    }

    @Test
    fun `group keeps the year header for every year`() {
        val sections = MonthSections.group(listOf(photo(1, nov1)), zone)
        assertEquals(1, sections.size)
        assertTrue(sections[0].firstOfYear)
    }
}
