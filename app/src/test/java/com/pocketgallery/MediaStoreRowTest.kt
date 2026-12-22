package com.pocketgallery

import com.pocketgallery.data.media.MediaStoreRow
import com.pocketgallery.data.media.MediaStoreRow.MediaCollection
import org.junit.Assert.assertEquals
import org.junit.Test

/** Consent requests must target the image/video collection, never `files`. */
class MediaStoreRowTest {

    @Test
    fun imagesUseImagesCollection() {
        assertEquals(MediaCollection.IMAGES, MediaStoreRow.collectionFor(isVideo = false))
    }

    @Test
    fun videosUseVideoCollection() {
        assertEquals(MediaCollection.VIDEO, MediaStoreRow.collectionFor(isVideo = true))
    }

    @Test
    fun mediaSelectionOnlyQueriesImages() {
        val (selection, args) = MediaStoreRow.mediaSelection()
        assertEquals("media_type=?", selection)
        assertEquals(listOf("1"), args.toList())
    }
}
