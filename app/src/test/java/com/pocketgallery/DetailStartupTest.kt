package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.detail.seedDetailPhotos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailStartupTest {

    private fun photo(id: Long) = PhotoEntity(
        id = id,
        bucketId = "1",
        bucketName = "Camera",
        relativePath = "DCIM/Camera",
        displayName = "$id.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 100,
        height = 100,
        sizeBytes = 1000L,
        dateTakenMs = 0L,
        dateModifiedMs = 0L,
    )

    @Test
    fun `viewer seed follows the requested photo order and drops unknown ids`() {
        val seed = seedDetailPhotos(
            photoIds = listOf(3L, 1L, 99L),
            initialPhotos = listOf(photo(1L), photo(2L), photo(3L)),
        )
        assertEquals(listOf(3L, 1L), seed.map { it.id })
    }

    @Test
    fun `missing initial photos leave seeding empty`() {
        assertTrue(seedDetailPhotos(listOf(1L, 2L), emptyList()).isEmpty())
    }
}
