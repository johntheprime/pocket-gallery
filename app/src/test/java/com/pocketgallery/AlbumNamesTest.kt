package com.pocketgallery

import com.pocketgallery.data.media.AlbumNames
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumNamesTest {

    @Test
    fun `free name is kept`() {
        assertEquals("Camera", AlbumNames.uniqueFor("Camera", "42", emptySet()))
    }

    @Test
    fun `collision appends the bucket id`() {
        assertEquals(
            "Camera (42)",
            AlbumNames.uniqueFor("Camera", "42", setOf("Camera")),
        )
    }

    @Test
    fun `repeated collisions stay unique`() {
        val taken = setOf("Camera", "Camera (42)", "Camera (42-2)")
        assertEquals("Camera (42-3)", AlbumNames.uniqueFor("Camera", "42", taken))
    }

    @Test
    fun `blank bucket name falls back to the id`() {
        assertEquals("Album 42", AlbumNames.uniqueFor("", "42", emptySet()))
    }
}
