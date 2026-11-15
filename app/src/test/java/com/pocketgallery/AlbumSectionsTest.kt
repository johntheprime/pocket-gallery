package com.pocketgallery

import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.ui.albums.AlbumSections
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumSectionsTest {

    private fun album(id: Long, archived: Boolean) = AlbumEntity(
        id = id,
        name = "album-$id",
        isSystem = id % 2 == 0L,
        bucketId = null,
        createdAtMs = 0,
        archived = archived,
    )

    @Test
    fun `archived albums split out of the main list`() {
        val split = AlbumSections.split(
            listOf(album(1, false), album(2, true), album(3, false), album(4, true)),
        )
        assertEquals(listOf(1L, 3L), split.active.map { it.id })
        assertEquals(listOf(2L, 4L), split.archived.map { it.id })
    }

    @Test
    fun `empty input stays empty`() {
        val split = AlbumSections.split(emptyList())
        assertEquals(0, split.active.size)
        assertEquals(0, split.archived.size)
    }
}
