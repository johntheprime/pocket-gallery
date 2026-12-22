package com.pocketgallery.data.search

import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.SearchDao
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.db.entity.SearchDocEntity
import com.pocketgallery.data.text.BigramTokenizer

/**
 * Owns the `search_doc` content rows (and therefore the FTS index, which Room
 * keeps in sync via triggers). Every code path that changes what a photo can
 * be found by goes through here:
 * - indexer → filenames (+ system bucket album names) for touched photos,
 * - OCR pipeline → the recognized text (phase 3).
 */
class SearchDocWriter(
    private val photoDao: PhotoDao,
    private val searchDao: SearchDao,
) {
    companion object {
        const val KIND_OCR = "OCR"
        const val KIND_FILENAME = "FILENAME"
        const val KIND_ALBUM = "ALBUM"
    }

    /** Replace the filename + album docs of [photos] (OCR docs untouched). */
    suspend fun reindexGalleryDocs(photos: List<PhotoEntity>) {
        if (photos.isEmpty()) return
        val ids = photos.map { it.id }
        for (chunk in ids.chunked(900)) {
            searchDao.deleteDocsForPhotos(chunk, KIND_FILENAME)
            searchDao.deleteDocsForPhotos(chunk, KIND_ALBUM)
        }
        val bucketAlbumNames = bucketAlbumNames()
        val docs = ArrayList<SearchDocEntity>(photos.size * 2)
        for (photo in photos) {
            BigramTokenizer.segmentForIndex(photo.displayName)
                .takeIf { it.isNotBlank() }
                ?.let { docs.add(SearchDocEntity(photoId = photo.id, kind = KIND_FILENAME, content = it)) }

            val albumName = bucketAlbumNames[photo.bucketId] ?: continue
            BigramTokenizer.segmentForIndex(albumName)
                .takeIf { it.isNotBlank() }
                ?.let { docs.add(SearchDocEntity(photoId = photo.id, kind = KIND_ALBUM, content = it)) }
        }
        searchDao.insertDocs(docs)
    }

    /** Replace the OCR doc of one photo after its lines change. */
    suspend fun writeOcrDoc(photoId: Long, lines: List<String>) {
        searchDao.deleteDocs(photoId, KIND_OCR)
        val content = BigramTokenizer.segmentForIndex(lines.joinToString("\n"))
        if (content.isNotBlank()) {
            searchDao.insertDocs(listOf(SearchDocEntity(photoId = photoId, kind = KIND_OCR, content = content)))
        }
    }

    /** Remove OCR docs when a file changed or was re-OCRed wholesale. */
    suspend fun dropOcrDocs(photoIds: List<Long>) {
        for (chunk in photoIds.chunked(900)) {
            searchDao.deleteDocsForPhotos(chunk, KIND_OCR)
        }
    }

    /**
     * bucketId → bucket display name straight from the photo rows (the album
     * table is gone; MediaStore buckets are the only system albums).
     */
    private suspend fun bucketAlbumNames(): Map<String, String> =
        photoDao.distinctBuckets()
            .filter { it.bucketId.isNotBlank() && it.bucketName.isNotBlank() }
            .associate { it.bucketId to it.bucketName }
}
