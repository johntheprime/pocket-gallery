package com.pocketgallery.data.compress

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.MediaOverwrite
import com.pocketgallery.data.media.MediaStoreRow
import com.pocketgallery.data.media.OriginalsAlbum
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.model.StyleTag
import com.pocketgallery.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/** Count and bytes of the backup original copies currently in the system album. */
data class OriginalsSummary(
    val count: Int = 0,
    val bytes: Long = 0L,
)

/** A published original copy in the system album. */
data class PublishedOriginal(
    val id: Long,
    val displayName: String,
    val sizeBytes: Long,
)

/**
 * Merge the fresh MediaStore row after a restore with the state we own. The
 * compressed row's OCR/style flags survive; the backup link is cleared
 * because the original now *is* the photo.
 */
internal fun restoredEntity(
    compressed: PhotoEntity,
    backup: PhotoEntity,
    fresh: PhotoEntity,
    writtenBytes: Long,
): PhotoEntity = fresh.copy(
    sizeBytes = writtenBytes,
    width = backup.width,
    height = backup.height,
    mime = backup.mime,
    dateTakenMs = compressed.originalDateTakenMs ?: compressed.dateTakenMs,
    dateModifiedMs = fresh.dateModifiedMs,
    styleTag = compressed.styleTag,
    ocrStatus = compressed.ocrStatus,
    compressedAtMs = null,
    originalSizeBytes = null,
    originalDateTakenMs = null,
    originalBackupId = null,
    originalBackupSizeBytes = null,
    originalBackupName = null,
)

/**
 * `Release originals` only ever targets backup rows (`backupOfPhotoId != null`).
 * Compressed library photos are never candidates, whatever the caller passes.
 */
internal fun releaseableBackupIds(photos: List<PhotoEntity>): List<Long> =
    photos.filter { it.backupOfPhotoId != null }.map { it.id }

/**
 * Owns the original copies of compressed photos. They live as ordinary
 * MediaStore images in a dedicated system album, so the user can see and
 * restore them. Compression never deletes; `Release originals` (one explicit
 * confirmation) removes only these backup copies and leaves compressed photos
 * untouched.
 */
class OriginalsRepository(
    private val context: Context,
    private val photoDao: PhotoDao,
    private val settings: SettingsStore,
) {

    fun observeBackups(): Flow<List<PhotoEntity>> =
        photoDao.observeBackupIds()
            .distinctUntilChanged()
            .map { ids ->
                val result = ArrayList<PhotoEntity>(ids.size)
                for (chunk in ids.chunked(900)) result.addAll(photoDao.byIds(chunk))
                result
            }

    suspend fun backups(): List<PhotoEntity> = withContext(Dispatchers.IO) {
        val ids = photoDao.observeBackupIds().first()
        val result = ArrayList<PhotoEntity>(ids.size)
        for (chunk in ids.chunked(900)) result.addAll(photoDao.byIds(chunk))
        result
    }

    suspend fun totalBackupBytes(): Long = backups().sumOf { it.sizeBytes }

    /** Resolve (and remember) the originals album name, never clobbering a system album. */
    suspend fun albumName(): String = withContext(Dispatchers.IO) {
        settings.originalsAlbumNamePersisted()?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        val existing = systemBucketNames() +
            photoDao.distinctBuckets().map { it.bucketName }
        val name = OriginalsAlbum.resolveName(existing)
        settings.setOriginalsAlbumName(name)
        name
    }

    /**
     * Publish [bytes] as the original of [photo] and return its display name.
     * Called *before* the in-place overwrite, so a failed write still leaves a
     * visible original the user can restore.
     */
    suspend fun insertOriginal(photo: PhotoEntity, bytes: ByteArray): PublishedOriginal? =
        withContext(Dispatchers.IO) {
            val album = albumName()
            val ext = photo.displayName.substringAfterLast('.', "jpg")
            val name = OriginalsAlbum.displayName(photo.id, System.currentTimeMillis(), ext)
            val takenMs = photo.originalDateTakenMs ?: photo.dateTakenMs
            // MediaProvider re-derives DATE_TAKEN when the pending row is
            // published: camera JPEGs carry EXIF so they keep the capture date,
            // but screenshots and downloads without EXIF fall back to the
            // publish time. Stamp the date into the copy so the system album
            // shows the real capture date too.
            val publishedBytes = withCaptureDate(bytes, takenMs, ext)
            var insertedId: Long? = null
            try {
                val id = OriginalsAlbum.insert(
                    resolver = context.contentResolver,
                    albumName = album,
                    displayName = name,
                    mime = photo.mime,
                    dateTakenMs = takenMs,
                    dateModifiedMs = photo.dateModifiedMs,
                    bytes = publishedBytes,
                ) ?: return@withContext null
                insertedId = id
                photoDao.upsertAll(
                    listOf(
                        PhotoEntity(
                            id = id,
                            bucketId = OriginalsAlbum.bucketIdOf(context.contentResolver, id) ?: "",
                            bucketName = album,
                            relativePath = OriginalsAlbum.directory(album),
                            displayName = name,
                            mime = photo.mime,
                            isVideo = false,
                            width = photo.width,
                            height = photo.height,
                            sizeBytes = publishedBytes.size.toLong(),
                            dateTakenMs = takenMs,
                            dateModifiedMs = photo.dateModifiedMs,
                            styleTag = StyleTag.UNKNOWN.name,
                            ocrStatus = OcrStatus.NOT_RUN.name,
                            backupOfPhotoId = photo.id,
                        ),
                    ),
                )
                // Link both rows before the overwrite. If the in-place write
                // or row refresh fails, the original is still restorable.
                photoDao.setOriginalBackup(photo.id, id, publishedBytes.size.toLong(), name)
                PublishedOriginal(id, name, publishedBytes.size.toLong())
            } catch (e: CancellationException) {
                insertedId?.let {
                    OriginalsAlbum.delete(context.contentResolver, it)
                    photoDao.deleteByIds(listOf(it))
                }
                photoDao.clearOriginalBackup(listOf(photo.id))
                throw e
            } catch (t: Exception) {
                // A half-published original is worse than no original at all.
                insertedId?.let {
                    OriginalsAlbum.delete(context.contentResolver, it)
                    photoDao.deleteByIds(listOf(it))
                }
                photoDao.clearOriginalBackup(listOf(photo.id))
                null
            }
        }

    /**
     * Add a capture date to the published copy. Pixels are untouched; only the
     * EXIF date tags are normalised, so a scanner that ignores DATE_TAKEN
     * writes still recovers the instant the photo was actually taken.
     */
    private fun withCaptureDate(bytes: ByteArray, dateTakenMs: Long, extension: String): ByteArray {
        val ext = extension.trim().trim('.').ifEmpty { "jpg" }
        val temp = File.createTempFile("pg-original-date", ".$ext", context.cacheDir)
        return try {
            temp.writeBytes(bytes)
            runCatching {
                val exif = ExifInterface(temp.absolutePath)
                val stamp = exifDateLocal(dateTakenMs)
                exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, stamp.dateTime)
                exif.setAttribute(ExifInterface.TAG_DATETIME, stamp.dateTime)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, stamp.offset)
                exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, stamp.offset)
                exif.saveAttributes()
            }.onFailure { Log.w(TAG, "Could not stamp the capture date on the original copy", it) }
            temp.readBytes()
        } finally {
            temp.delete()
        }
    }

    /**
     * Correct originals published by earlier builds: their room rows picked up
     * MediaStore's publish-time DATE_TAKEN on the first sync. The compressed
     * photo still holds the true baseline, so it is authoritative here.
     */
    suspend fun repairDates(): Int = withContext(Dispatchers.IO) {
        val backs = backups()
        if (backs.isEmpty()) return@withContext 0
        val targetIds = backs.mapNotNull { it.backupOfPhotoId }.distinct()
        val targets = HashMap<Long, PhotoEntity>(targetIds.size)
        for (chunk in targetIds.chunked(900)) {
            for (target in photoDao.byIds(chunk)) targets[target.id] = target
        }
        val fixes = backs.mapNotNull { backup ->
            val target = targets[backup.backupOfPhotoId] ?: return@mapNotNull null
            val correct = target.originalDateTakenMs ?: target.dateTakenMs
            if (backup.dateTakenMs == correct) null else backup.copy(dateTakenMs = correct)
        }
        if (fixes.isNotEmpty()) photoDao.upsertAll(fixes)
        fixes.size
    }

    /** Bucket display names currently exposed by MediaStore (for album-name collision checks). */
    private fun systemBucketNames(): Set<String> = runCatching {
        val names = LinkedHashSet<String>()
        val projection = arrayOf(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
        val selection = "(${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR " +
            "${MediaStore.Files.FileColumns.MEDIA_TYPE}=?)"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
        )
        context.contentResolver.query(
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

    /** Permanently remove an original copy we created. Never touches the compressed photo. */
    suspend fun discard(backupId: Long): Boolean = withContext(Dispatchers.IO) {
        val backup = photoDao.byId(backupId) ?: return@withContext false
        val targetId = backup.backupOfPhotoId ?: return@withContext false
        // A row the user already removed from the system gallery is already
        // disposed of; only refuse when the MediaStore row still exists.
        if (!OriginalsAlbum.delete(context.contentResolver, backupId) &&
            queryFresh(backupId) != null
        ) return@withContext false
        photoDao.deleteByIds(listOf(backupId))
        photoDao.clearOriginalBackup(listOf(targetId))
        true
    }

    suspend fun discardAll(): Int = withContext(Dispatchers.IO) {
        var removed = 0
        for (id in releaseableBackupIds(backups())) if (discard(id)) removed++
        removed
    }

    /** Replace the compressed photo with its kept original and remove the copy. */
    suspend fun restore(backupId: Long, targetId: Long): Boolean = withContext(Dispatchers.IO) {
        val backup = photoDao.byId(backupId) ?: return@withContext false
        val compressed = photoDao.byId(targetId) ?: return@withContext false
        if (backup.backupOfPhotoId != targetId || compressed.originalBackupId != backupId) {
            return@withContext false
        }
        val uri = MediaStoreRow.itemUri(isVideo = false, id = backupId)
        val bytes = readBytes(uri)
        val targetUri = MediaStoreRow.itemUri(isVideo = false, id = targetId)
        // After this point the original is being written; keep the copy until
        // the row is verified, even if the caller cancels.
        MediaOverwrite.write(context, targetUri, bytes)
        val path = mediaFilePath(compressed, targetUri)
        if (path != null) {
            android.media.MediaScannerConnection.scanFile(context, arrayOf(path), arrayOf(backup.mime)) { _, _ -> }
        }
        val fresh = queryFresh(targetId) ?: return@withContext false
        if (!OriginalsAlbum.delete(context.contentResolver, backupId) &&
            queryFresh(backupId) != null
        ) return@withContext false
        val merged = restoredEntity(compressed, backup, fresh, bytes.size.toLong())
        photoDao.upsertAll(listOf(merged))
        photoDao.deleteByIds(listOf(backupId))
        true
    }

    private fun readBytes(uri: Uri): ByteArray =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Cannot read original $uri")

    private fun queryFresh(id: Long): PhotoEntity? = context.contentResolver.query(
        MediaStoreRow.filesCollection(),
        MediaStoreRow.PROJECTION,
        "_id=?",
        arrayOf(id.toString()),
        null,
    )?.use { c -> if (c.moveToFirst()) MediaStoreRow.Row.fromCursor(c)?.toEntity() else null }

    private fun mediaFilePath(photo: PhotoEntity, uri: Uri): String? {
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
            }
        }
        val relative = photo.relativePath.trim('/')
        if (relative.isEmpty() || photo.displayName.isBlank()) return null
        return File(Environment.getExternalStorageDirectory(), "$relative/${photo.displayName}").absolutePath
    }

    private companion object {
        const val TAG = "OriginalsRepository"
    }
}
