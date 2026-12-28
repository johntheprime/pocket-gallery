package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.ui.detail.DetailPageMath
import com.pocketgallery.ui.detail.DetailPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailPagesTest {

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
    fun `window clamps at both ends and handles invalid centers`() {
        assertEquals(3..7, DetailPageMath.window(10, 5, 2))
        assertEquals(0..2, DetailPageMath.window(10, 0, 2))
        assertEquals(7..9, DetailPageMath.window(10, 9, 2))
        assertEquals(5..5, DetailPageMath.window(10, 5, 0))
        assertTrue(DetailPageMath.window(0, 0, 2).isEmpty())
        assertTrue(DetailPageMath.window(10, -1, 2).isEmpty())
        assertTrue(DetailPageMath.window(10, 10, 2).isEmpty())
        assertTrue(DetailPageMath.window(10, 5, -1).isEmpty())
    }

    @Test
    fun `missing ids only covers the current window minus loaded rows`() {
        val ids = listOf(10L, 20L, 30L, 40L, 50L)
        assertEquals(
            listOf(20L),
            DetailPageMath.missingIds(ids, center = 0, radius = 1, loaded = setOf(10L)),
        )
        assertEquals(
            listOf(20L, 50L),
            DetailPageMath.missingIds(ids, center = 2, radius = 2, loaded = setOf(10L, 30L, 40L)),
        )
        assertTrue(
            DetailPageMath.missingIds(ids, center = 2, radius = 1, loaded = ids.toSet())
                .isEmpty(),
        )
        assertTrue(DetailPageMath.missingIds(ids, center = 9, radius = 1, loaded = emptySet()).isEmpty())
    }

    @Test
    fun `pages keep ordered ids and merge loaded rows without dropping earlier ones`() {
        val pages = DetailPages(initialIds = listOf(2L, 1L), initialPhotos = listOf(photo(1L)))
        assertEquals(listOf(2L, 1L), pages.ids.value)
        assertEquals("1.jpg", pages.get(1L)?.displayName)
        assertNull(pages.get(2L))

        pages.setIds(listOf(9L, 2L, 1L), photos = listOf(photo(2L), photo(9L)))
        assertEquals(listOf(9L, 2L, 1L), pages.ids.value)
        assertEquals("2.jpg", pages.get(2L)?.displayName)
        assertEquals("1.jpg", pages.get(1L)?.displayName)
        assertEquals("9.jpg", pages.get(9L)?.displayName)

        pages.put(photo(2L).copy(displayName = "2-updated.jpg"))
        assertEquals("2-updated.jpg", pages.get(2L)?.displayName)
    }
}
