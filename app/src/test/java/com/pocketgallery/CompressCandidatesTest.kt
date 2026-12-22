package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.compress.CompressCandidates
import com.pocketgallery.ui.compress.TextStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressCandidatesTest {

    private fun photo(
        id: Long,
        sizeKb: Long,
        video: Boolean = false,
        compressed: Boolean = false,
    ) = PhotoEntity(
        id = id,
        bucketId = "b",
        bucketName = "Camera",
        relativePath = "DCIM/",
        displayName = "$id.jpg",
        mime = "image/jpeg",
        isVideo = video,
        width = 100,
        height = 100,
        sizeBytes = sizeKb * 1024,
        dateTakenMs = 0,
        dateModifiedMs = 0,
        compressedAtMs = if (compressed) 5L else null,
    )

    @Test
    fun `eligible skips videos compressed photos and small photos`() {
        val photos = listOf(
            photo(1, 500),
            photo(2, 50),
            photo(3, 500, video = true),
            photo(4, 500, compressed = true),
            photo(5, 101),
        )
        assertEquals(listOf(1L, 5L), CompressCandidates.eligible(photos, 100).map { it.id })
    }

    @Test
    fun `text-heavy threshold defaults to 100 recognized characters`() {
        assertEquals(100, CompressCandidates.DEFAULT_MIN_CHARS)
        assertTrue(CompressCandidates.isTextHeavy(TextStats(2, 100)))
        assertTrue(CompressCandidates.isTextHeavy(TextStats(5, 600)))
        assertFalse(CompressCandidates.isTextHeavy(TextStats(5, 99)))
        assertFalse(CompressCandidates.isTextHeavy(TextStats(1, 500), minChars = 600))
        assertFalse(CompressCandidates.isTextHeavy(null))
        // A lower chosen threshold admits shorter text.
        assertTrue(CompressCandidates.isTextHeavy(TextStats(1, 20), minChars = 20))
    }

    @Test
    fun `recommended keeps only eligible text-heavy photos`() {
        val photos = listOf(photo(1, 500), photo(2, 500), photo(3, 500), photo(4, 50))
        val stats = mapOf(
            1L to TextStats(3, 120),
            2L to TextStats(1, 400),
            3L to TextStats(3, 100),
            4L to TextStats(9, 999),
        )
        assertEquals(
            listOf(1L, 2L, 3L),
            CompressCandidates.recommended(photos, 100, stats).map { it.id },
        )
        assertEquals(
            listOf(2L),
            CompressCandidates.recommended(photos, 100, stats, minChars = 300).map { it.id },
        )
    }
}
