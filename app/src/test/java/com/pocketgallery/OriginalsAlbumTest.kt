package com.pocketgallery

import com.pocketgallery.data.media.OriginalsAlbum
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OriginalsAlbumTest {

    @Test
    fun `default album name falls back when a system album already owns it`() {
        assertEquals(OriginalsAlbum.DEFAULT_NAME, OriginalsAlbum.resolveName(emptySet()))
        assertEquals(OriginalsAlbum.DEFAULT_NAME, OriginalsAlbum.resolveName(setOf("Camera")))
        assertEquals(
            OriginalsAlbum.FALLBACK_NAME,
            OriginalsAlbum.resolveName(setOf("pocketgallery originals")),
        )
    }

    @Test
    fun `album name is sanitised before becoming a MediaStore path`() {
        assertEquals("Pictures/PocketGallery_Originals/", OriginalsAlbum.directory("PocketGallery Originals"))
        assertEquals("Pictures/pg_originals/", OriginalsAlbum.directory("../../pg originals"))
    }

    @Test
    fun `backup display name carries the linked photo id`() {
        val name = OriginalsAlbum.displayName(42L, 1_700_000_000_000L, ".jpeg")
        assertEquals("pg-original-42-1700000000000.jpeg", name)
        assertEquals(42L, OriginalsAlbum.linkedPhotoId(name))
        assertEquals(42L, OriginalsAlbum.linkedPhotoId("  $name  "))
        assertNull(OriginalsAlbum.linkedPhotoId("IMG_0042.jpg"))
    }
}
