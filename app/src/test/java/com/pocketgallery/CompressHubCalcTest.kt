package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.compress.CompressActionData
import com.pocketgallery.ui.compress.CompressFilter
import com.pocketgallery.ui.compress.CompressGroups
import com.pocketgallery.ui.compress.CompressHubCalc
import com.pocketgallery.ui.compress.CompressPhase
import com.pocketgallery.ui.compress.CompressWay
import com.pocketgallery.ui.compress.TextStats
import com.pocketgallery.ui.compress.compressPhase
import com.pocketgallery.ui.gallery.CompressEstimate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CompressHubCalcTest {

    private val utc = ZoneId.of("UTC")

    private fun photo(
        id: Long,
        timeMs: Long,
        sizeKb: Long = 500,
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
        sizeBytes = sizeKb * 1024,
        dateTakenMs = timeMs,
        dateModifiedMs = timeMs,
    )

    private fun ms(year: Int, month: Int, day: Int): Long =
        LocalDate.of(year, month, day)
            .atStartOfDay(utc)
            .toInstant()
            .toEpochMilli()

    @Test
    fun `compute builds groups and prunes stale month and folder selections`() {
        val dec = ms(2026, 12, 5)
        val photos = listOf(
            photo(1, dec, bucket = "Screenshots", path = "Pictures/Screenshots/"),
            photo(2, dec, sizeKb = 50),
            photo(3, dec, bucket = "Camera", path = "DCIM/Camera/"),
        )
        val stats = mapOf(
            1L to TextStats(5, 600),
            3L to TextStats(1, 20),
        )
        val staleFilter = CompressFilter(
            minChars = 100,
            months = setOf("month-2025-01"),
            folders = setOf(CompressGroups.folderKey(photos[0])),
        )

        val result = CompressHubCalc.compute(
            photos = photos,
            targetKb = 100,
            minChars = 100,
            stats = stats,
            requested = staleFilter,
            zone = utc,
        )

        assertEquals(listOf(1L, 3L), result.candidates.map { it.id })
        assertEquals(1, result.months.size)
        assertEquals(2, result.folders.size)
        assertTrue(result.filter.months.isEmpty())
        assertEquals(setOf(CompressGroups.folderKey(photos[0])), result.filter.folders)
        assertEquals(listOf(1L), result.matched.map { it.id })
    }

    @Test
    fun `default filter follows persisted min chars and keeps all months and folders`() {
        val photos = listOf(photo(1, ms(2026, 12, 1)))
        val stats = mapOf(1L to TextStats(2, 150))

        val result = CompressHubCalc.compute(
            photos = photos,
            targetKb = 100,
            minChars = 120,
            stats = stats,
            requested = null,
            zone = utc,
        )

        assertEquals(CompressFilter(minChars = 120), result.filter)
        assertEquals(listOf(1L), result.matched.map { it.id })
    }

    @Test
    fun `loading never flashes all done before the first result loads`() {
        assertEquals(
            CompressPhase.Loading,
            compressPhase(running = false, finished = null, loaded = false, candidateCount = 0),
        )
        assertEquals(
            CompressPhase.AllDone,
            compressPhase(running = false, finished = null, loaded = true, candidateCount = 0),
        )
    }

    @Test
    fun `stale candidates keep ready phase while refreshing and running wins`() {
        assertEquals(
            CompressPhase.Ready,
            compressPhase(running = false, finished = null, loaded = true, candidateCount = 5),
        )
        assertEquals(
            CompressPhase.Done,
            compressPhase(running = false, finished = 3, loaded = true, candidateCount = 0),
        )
        assertEquals(
            CompressPhase.Running,
            compressPhase(running = true, finished = 3, loaded = true, candidateCount = 0),
        )
    }

    @Test
    fun `compress way picks the primary batch and offers the other as alternative`() {
        val base = CompressActionData(
            way = CompressWay.MATCHED,
            matchedCount = 7,
            candidateCount = 20,
            estimate = CompressEstimate(7, 700L, 100),
            recommended = true,
            note = "",
        )
        assertEquals(7, base.primaryCount)
        assertEquals(20, base.alternativeCount)
        val all = base.copy(way = CompressWay.ALL)
        assertEquals(20, all.primaryCount)
        assertEquals(7, all.alternativeCount)
        // Once any condition is selected, never offer "Compress all" as a
        // neighbouring alternative that could be mis-tapped.
        assertEquals(0, base.copy(conditionsActive = true).alternativeCount)
        assertEquals(0, all.copy(conditionsActive = true).alternativeCount)
    }

    @Test
    fun `estimateBatch keeps only chosen candidates and sums their sizes`() {
        val dec = ms(2026, 12, 5)
        val photos = listOf(
            photo(1, dec, sizeKb = 500),
            photo(2, dec, sizeKb = 200),
            photo(3, dec, sizeKb = 50),
        )
        val (ids, estimate) = CompressHubCalc.estimateBatch(
            candidates = photos,
            ids = setOf(1L, 3L, 99L),
            targetKb = 100,
        )
        assertEquals(listOf(1L), ids)
        assertEquals(1, estimate.count)
        assertEquals(500L * 1024, estimate.currentBytes)
        assertEquals(100L * 1024, estimate.targetCeilingBytes)
    }

    @Test
    fun `custom conditions differ from the recommended default`() {
        val recommended = CompressFilter(minChars = 100)
        assertEquals(false, recommended.isCustom(100))
        assertEquals(true, CompressFilter(minChars = 200).isCustom(100))
        assertEquals(true, CompressFilter(minChars = null).isCustom(100))
        assertEquals(
            true,
            recommended.copy(months = setOf("month-2026-12")).isCustom(100),
        )
        assertEquals(
            true,
            recommended.copy(folders = setOf("folder-Camera|DCIM/Camera")).isCustom(100),
        )
    }
}
