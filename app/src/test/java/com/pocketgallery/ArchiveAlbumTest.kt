package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.ArchiveAlbum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchiveAlbumTest {

    private fun photo(
        archived: Boolean = false,
        relativePath: String = "DCIM/Camera/",
        originalPath: String? = null,
        isVideo: Boolean = false,
    ) = PhotoEntity(
        id = 7,
        bucketId = "camera",
        bucketName = "Camera",
        relativePath = relativePath,
        displayName = "IMG_0007.jpg",
        mime = if (isVideo) "video/mp4" else "image/jpeg",
        isVideo = isVideo,
        width = 100,
        height = 100,
        sizeBytes = 1,
        dateTakenMs = 1,
        dateModifiedMs = 2,
        archived = archived,
        originalRelativePath = originalPath,
    )

    @Test
    fun `archive album name avoids an existing archived bucket case-insensitively`() {
        assertEquals(ArchiveAlbum.DEFAULT_ARCHIVE_ALBUM, ArchiveAlbum.resolveName(emptySet()))
        assertEquals(ArchiveAlbum.DEFAULT_ARCHIVE_ALBUM, ArchiveAlbum.resolveName(setOf("Camera")))
        assertEquals(
            ArchiveAlbum.FALLBACK_ARCHIVE_ALBUM,
            ArchiveAlbum.resolveName(setOf("Archived", "Camera")),
        )
        assertEquals(
            ArchiveAlbum.FALLBACK_ARCHIVE_ALBUM,
            ArchiveAlbum.resolveName(setOf("ARCHIVED")),
        )
    }

    @Test
    fun `album name is sanitised before becoming a MediaStore path`() {
        assertEquals("DCIM/archived/", ArchiveAlbum.archiveDir("archived"))
        assertEquals("DCIM/pg_archived/", ArchiveAlbum.archiveDir("../../pg archived"))
    }

    @Test
    fun `archive target skips a photo already in the album`() {
        assertNull(
            ArchiveAlbum.relocationTarget(
                photo(relativePath = "DCIM/archived/"),
                "DCIM/archived/",
                true,
            ),
        )
        assertEquals(
            "DCIM/archived/",
            ArchiveAlbum.relocationTarget(photo(), "DCIM/archived/", true),
        )
    }

    @Test
    fun `unarchive restores the saved folder instead of staying in the album`() {
        assertEquals(
            "DCIM/Camera/",
            ArchiveAlbum.relocationTarget(
                photo(archived = true, relativePath = "DCIM/archived/", originalPath = "DCIM/Camera/"),
                "DCIM/archived/",
                false,
            ),
        )
    }

    @Test
    fun `legacy archived photo with no saved path is not moved deeper into the album`() {
        assertEquals(
            "Pictures/",
            ArchiveAlbum.relocationTarget(
                photo(archived = true, relativePath = "DCIM/archived/"),
                "DCIM/archived/",
                false,
            ),
        )
        assertNull(
            ArchiveAlbum.relocationTarget(
                photo(archived = true, relativePath = "DCIM/Camera/"),
                "DCIM/archived/",
                false,
            ),
        )
    }

    @Test
    fun `videos fall back to the Movies folder when the original path is unknown`() {
        assertEquals(
            "Movies/",
            ArchiveAlbum.relocationTarget(
                photo(archived = true, relativePath = "DCIM/archived/", isVideo = true),
                "DCIM/archived/",
                false,
            ),
        )
    }
}
