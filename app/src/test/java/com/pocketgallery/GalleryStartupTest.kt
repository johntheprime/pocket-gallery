package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.gallery.showGalleryEmptyHint
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryStartupTest {

    @Test
    fun `loading state does not show the empty gallery hint`() {
        assertFalse(showGalleryEmptyHint(null))
    }

    @Test
    fun `empty gallery shows the hint only after the first emission`() {
        assertTrue(showGalleryEmptyHint(emptyList()))
    }

    @Test
    fun `non-empty gallery never shows the empty hint`() {
        val photo = PhotoEntity(
            id = 1L,
            bucketId = "1",
            bucketName = "Camera",
            relativePath = "DCIM/Camera",
            displayName = "a.jpg",
            mime = "image/jpeg",
            isVideo = false,
            width = 100,
            height = 100,
            sizeBytes = 1000L,
            dateTakenMs = 0L,
            dateModifiedMs = 0L,
        )
        assertFalse(showGalleryEmptyHint(listOf(photo)))
    }
}
