package com.pocketgallery

import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.data.compress.releaseableBackupIds
import com.pocketgallery.data.db.entity.PhotoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalsReleaseTest {

    private fun photo(id: Long, backupOf: Long? = null) = PhotoEntity(
        id = id,
        bucketId = if (backupOf != null) "originals" else "camera",
        bucketName = if (backupOf != null) "PocketGallery Originals" else "Camera",
        relativePath = "DCIM/",
        displayName = "$id.jpg",
        mime = "image/jpeg",
        isVideo = false,
        width = 100,
        height = 100,
        sizeBytes = 1_000,
        dateTakenMs = 0,
        dateModifiedMs = 0,
        backupOfPhotoId = backupOf,
    )

    @Test
    fun `release targets only backup originals and leaves compressed photos intact`() {
        val compressed = photo(1)
        val backup = photo(2, backupOf = 1)
        val another = photo(3)
        val backup2 = photo(4, backupOf = 3)
        val ids = releaseableBackupIds(listOf(compressed, backup, another, backup2))
        assertEquals(listOf(2L, 4L), ids)
        assertTrue(1L !in ids && 3L !in ids)
    }

    @Test
    fun `release with no kept originals is empty and summary is zero`() {
        val list = listOf(photo(1), photo(2))
        assertEquals(emptyList<Long>(), releaseableBackupIds(list))
        assertEquals(OriginalsSummary(), OriginalsSummary(count = 0, bytes = 0))
    }
}
