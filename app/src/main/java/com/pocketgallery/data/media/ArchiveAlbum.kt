package com.pocketgallery.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.provider.MediaStore
import android.util.Log
import com.pocketgallery.data.db.entity.PhotoEntity

/**
 * Archiving a photo synchronises it with a real system gallery album.
 *
 * MediaStore albums are directories: updating a row's `RELATIVE_PATH` moves the
 * file while keeping the same `_ID`, so the Room `archived` flag stays valid
 * and unarchive can move the photo back. Every MediaStore call is best-effort
 * — a ROM that refuses the move must never crash or lose the Room row.
 */
object ArchiveAlbum {

    private const val TAG = "ArchiveAlbum"

    /** Default system-album directory name for archived photos. */
    const val DEFAULT_ARCHIVE_ALBUM = "archived"
    /** Used when the system already owns an "archived" album, so we never clobber it. */
    const val FALLBACK_ARCHIVE_ALBUM = "pg-archived"

    private const val ARCHIVE_ROOT = "DCIM"
    private const val UNARCHIVE_IMAGE_DIR = "Pictures"
    private const val UNARCHIVE_VIDEO_DIR = "Movies"
    private const val NOMEDIA = ".nomedia"

    /**
     * Picks the archive album directory name: "archived" unless the system
     * already has an image/video bucket named "archived", in which case
     * "pg-archived". Case-insensitive, because gallery apps show the same
     * album for "Archived" and "archived" on case-insensitive storage.
     */
    fun resolveName(existingBucketNames: Collection<String>): String =
        if (existingBucketNames.any { it.equals(DEFAULT_ARCHIVE_ALBUM, ignoreCase = true) }) {
            FALLBACK_ARCHIVE_ALBUM
        } else {
            DEFAULT_ARCHIVE_ALBUM
        }

    /** Full MediaStore relative path for the archive album, e.g. "DCIM/pg-archived/". */
    fun archiveDir(albumName: String): String {
        // Only the last path segment is used: a persisted name must never turn
        // the archive directory into a path traversal.
        val leaf = albumName.trim().replace('\\', '/').substringAfterLast('/').trim()
        val safe = leaf.map {
            if (it.isLetterOrDigit() || it == '.' || it == '_' || it == '-') it else '_'
        }.joinToString("").trim('.').ifEmpty { DEFAULT_ARCHIVE_ALBUM }
        return "$ARCHIVE_ROOT/$safe/"
    }

    /** Reads the buckets MediaStore currently exposes, including empty-ish albums. */
    fun systemBuckets(resolver: ContentResolver): Set<String> = runCatching {
        val names = LinkedHashSet<String>()
        val projection = arrayOf(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val selection = "(${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR " +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE}=?)"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
        )
        resolver.query(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            projection,
            selection,
            args,
            null,
        )?.use { cursor ->
            val idx = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            if (idx >= 0) {
                while (cursor.moveToNext()) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let(names::add)
                }
            }
        }
        names
    }.getOrDefault(emptySet())

    /**
     * Where [photo] should go for the requested archive state, or null when no
     * file move is needed. A legacy DB-only archived photo has no saved path,
     * so unarchiving it leaves the file alone instead of moving it *into* the
     * archive album.
     */
    fun relocationTarget(photo: PhotoEntity, archiveDir: String, archived: Boolean): String? {
        val current = normalizedDir(photo.relativePath)
        val archive = normalizedDir(archiveDir)
        if (archived) return if (current == archive) null else archive

        val original = photo.originalRelativePath?.let(::normalizedDir)?.takeIf {
            it.isNotBlank() && it != archive && !it.contains(NOMEDIA, ignoreCase = true)
        }
        if (original != null) return original
        // Only a photo actually sitting in the archive album needs a fallback.
        if (current != archive) return null
        val root = if (photo.isVideo) UNARCHIVE_VIDEO_DIR else UNARCHIVE_IMAGE_DIR
        return "$root/"
    }

    /**
     * Relocates [photo] to [targetDir] by updating its MediaStore row in place.
     * `_ID` is preserved, and the original dates are written back so the next
     * index pass does not mistake the folder move for a file edit and drop OCR.
     * Returns true only when the row was updated (no-op moves count as success
     * via [relocationTarget] returning null).
     */
    fun relocate(resolver: ContentResolver, photo: PhotoEntity, targetDir: String): Boolean {
        if (targetDir.isBlank()) return false
        val collection = if (photo.isVideo) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.RELATIVE_PATH, normalizedDir(targetDir))
            val name = photo.displayName.trim().ifEmpty {
                "pg-${photo.id}${if (photo.isVideo) ".mp4" else ".jpg"}"
            }
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            // A folder move must not look like a content edit to the indexer.
            put(
                MediaStore.MediaColumns.DATE_MODIFIED,
                (photo.dateModifiedMs / 1000L).coerceAtLeast(0L),
            )
            if (photo.dateTakenMs > 0L) {
                put(MediaStore.MediaColumns.DATE_TAKEN, photo.dateTakenMs)
            }
        }
        // Update the item URI, not the whole collection. MediaProvider rejects
        // collection-wide RELATIVE_PATH updates from apps that do not own every
        // row ("not part of a well-defined collection"); the item URI is the
        // supported way to move one photo with MANAGE_MEDIA or write consent.
        val item = ContentUris.withAppendedId(collection, photo.id)
        return runCatching {
            resolver.update(item, values, null, null) > 0
        }.onFailure { error ->
            Log.w(TAG, "Could not move photo ${photo.id} to $targetDir", error)
        }.getOrDefault(false)
    }

    private fun normalizedDir(path: String): String =
        path.trim().trim('/').replace('\\', '/').let { if (it.isEmpty()) it else "$it/" }
}
