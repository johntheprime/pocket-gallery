package com.pocketgallery.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.provider.MediaStore
import android.util.Log

/**
 * Originals of compressed photos are published as real MediaStore images in a
 * dedicated system album. The compressed photo keeps its own MediaStore row in
 * its original folder; this album is the user-visible place to review, restore
 * or discard the pre-compression copy.
 *
 * MediaStore albums are directories. Inserting with `IS_PENDING` keeps the new
 * row invisible until the bytes are written, and the row is ours, so we can
 * delete it without asking for system consent. The pure naming helpers are
 * framework-free and unit-tested.
 */
object OriginalsAlbum {

    private const val TAG = "OriginalsAlbum"

    const val DEFAULT_NAME = "PocketGallery Originals"
    const val FALLBACK_NAME = "pg-originals"
    private const val ROOT = "Pictures"

    private val BACKUP_NAME = Regex("pg-original-(\\d+)-\\d+\\.[A-Za-z0-9]+")

    /** Never clobber a system album that already owns the default name. */
    fun resolveName(existingBucketNames: Collection<String>): String =
        if (existingBucketNames.any { it.equals(DEFAULT_NAME, ignoreCase = true) }) {
            FALLBACK_NAME
        } else {
            DEFAULT_NAME
        }

    /** MediaStore RELATIVE_PATH for [albumName]; only the safe leaf is used. */
    fun directory(albumName: String): String {
        val leaf = albumName.trim().replace('\\', '/').substringAfterLast('/').trim()
        val safe = leaf.map {
            if (it.isLetterOrDigit() || it == '.' || it == '_' || it == '-') it else '_'
        }.joinToString("").trim('.').ifEmpty { FALLBACK_NAME }
        return "$ROOT/$safe/"
    }

    /** Bucket id MediaStore derives for [albumName]'s directory. */
    fun bucketId(albumName: String): String =
        directory(albumName).trim('/').replace('/', '_')

    /** Actual bucket id of a published row (MediaProvider computes the hash). */
    fun bucketIdOf(resolver: ContentResolver, id: Long): String? = runCatching {
        resolver.query(
            MediaStoreRow.itemUri(isVideo = false, id = id),
            arrayOf(MediaStore.MediaColumns.BUCKET_ID),
            null, null, null,
        )?.use { c ->
            val idx = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
            if (c.moveToFirst() && idx >= 0 && !c.isNull(idx)) c.getString(idx) else null
        }
    }.getOrNull()

    /** Unambiguous name: the linked compressed photo id plus a timestamp. */
    fun displayName(photoId: Long, timestampMs: Long, extension: String): String {
        val ext = extension.trim().trim('.').ifEmpty { "jpg" }
        return "pg-original-$photoId-$timestampMs.$ext"
    }

    /** Photo id encoded in a backup display name, or null for unrelated files. */
    fun linkedPhotoId(displayName: String): Long? =
        BACKUP_NAME.matchEntire(displayName.trim())?.groupValues?.get(1)?.toLongOrNull()

    /** Insert the original bytes and return the new MediaStore row id. */
    suspend fun insert(
        resolver: ContentResolver,
        albumName: String,
        displayName: String,
        mime: String,
        dateTakenMs: Long,
        dateModifiedMs: Long,
        bytes: ByteArray,
    ): Long? = runCatching {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.RELATIVE_PATH, directory(albumName))
            put(MediaStore.MediaColumns.MIME_TYPE, mime.ifBlank { "image/jpeg" })
            put(MediaStore.MediaColumns.DATE_TAKEN, dateTakenMs.coerceAtLeast(0L))
            put(MediaStore.MediaColumns.DATE_MODIFIED, dateModifiedMs / 1000L)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Cannot write $uri")
            val published = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            check(resolver.update(uri, published, null, null) > 0)
            ContentUris.parseId(uri)
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }.onFailure { Log.w(TAG, "Could not publish the original into $albumName", it) }
        .getOrNull()

    /** Delete only a row we created in the originals album. */
    suspend fun delete(resolver: ContentResolver, id: Long): Boolean = runCatching {
        resolver.delete(MediaStoreRow.itemUri(isVideo = false, id = id), null, null) > 0
    }.onFailure { Log.w(TAG, "Could not discard original $id", it) }.getOrDefault(false)
}
