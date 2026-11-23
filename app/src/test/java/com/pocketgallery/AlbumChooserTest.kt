package com.pocketgallery

import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.ui.albums.matchingAlbumId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A typed album name should select an existing album, not silently no-op. */
class AlbumChooserTest {

    private fun album(id: Long, name: String, system: Boolean = false) =
        AlbumEntity(id = id, name = name, isSystem = system, bucketId = null, createdAtMs = 0L)

    @Test
    fun `existing name matches case-insensitively after trimming`() {
        val albums = listOf(album(7, "Trips"))
        assertEquals(7L, matchingAlbumId(albums, "  trips "))
    }

    @Test
    fun `a genuinely new name has no match`() {
        assertNull(matchingAlbumId(listOf(album(1, "Trips")), "Family"))
    }

    @Test
    fun `blank names never match`() {
        assertNull(matchingAlbumId(listOf(album(1, "Trips")), "   "))
    }

    @Test
    fun `system albums are not implicit membership targets`() {
        assertNull(matchingAlbumId(listOf(album(1, "Camera", system = true)), "Camera"))
    }
}
