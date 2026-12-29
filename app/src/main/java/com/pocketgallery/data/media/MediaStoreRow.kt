package com.pocketgallery.data.media

import android.content.ContentUris
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.model.StyleTag

/** Bucket of columns we need from every MediaStore row we care about. */
object MediaStoreRow {

    val PROJECTION = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.Files.FileColumns.MEDIA_TYPE,
        MediaStore.MediaColumns.MIME_TYPE,
        MediaStore.MediaColumns.SIZE,
        MediaStore.MediaColumns.WIDTH,
        MediaStore.MediaColumns.HEIGHT,
        MediaStore.MediaColumns.BUCKET_ID,
        MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.DATE_TAKEN,
    )

    /** Columns scanned for every image to detect renames, moves and edits. */
    val LIGHT_PROJECTION = arrayOf(
        MediaStore.MediaColumns._ID,
        MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.DISPLAY_NAME,
        MediaStore.MediaColumns.DATE_MODIFIED,
        MediaStore.MediaColumns.SIZE,
    )

    /** Cheap MediaStore row for the full reconciliation pass. */
    fun lightFromCursor(c: Cursor): StoreMeta? {
        val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
        if (c.isNull(idIdx)) return null
        return StoreMeta(
            id = c.getLong(idIdx),
            relativePath = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)) ?: "",
            displayName = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: "",
            dateModifiedMs = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)) * 1000L,
            sizeBytes = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)),
        )
    }

    fun filesCollection(): Uri =
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** MediaStore request APIs only accept image/video collection ids, not `files` ids. */
    enum class MediaCollection { IMAGES, VIDEO }

    fun collectionFor(isVideo: Boolean): MediaCollection =
        if (isVideo) MediaCollection.VIDEO else MediaCollection.IMAGES

    fun itemUri(isVideo: Boolean, id: Long): Uri = ContentUris.withAppendedId(
        when (collectionFor(isVideo)) {
            MediaCollection.IMAGES ->
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            MediaCollection.VIDEO ->
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        },
        id,
    )

    fun mediaSelection(): Pair<String, Array<String>> =
        "media_type=?" to arrayOf("1")

    /** Raw MediaStore row before it becomes a [PhotoEntity]. */
    data class Row(
        val id: Long,
        val mime: String,
        val isVideo: Boolean,
        val sizeBytes: Long,
        val width: Int,
        val height: Int,
        val bucketId: String,
        val bucketName: String,
        val relativePath: String,
        val displayName: String,
        val dateModifiedSec: Long,
        val dateTakenMs: Long?,
    ) {
        val isNomediaDir: Boolean get() = relativePath.contains(NOMEDIA)

        /** Month grouping uses DATE_TAKEN with DATE_MODIFIED as fallback. */
        val dateTakenOrModifiedMs: Long get() = dateTakenMs ?: (dateModifiedSec * 1000L)

        fun toEntity(): PhotoEntity = PhotoEntity(
            id = id,
            bucketId = bucketId,
            bucketName = bucketName,
            relativePath = relativePath,
            displayName = displayName,
            mime = mime,
            isVideo = isVideo,
            width = width,
            height = height,
            sizeBytes = sizeBytes,
            dateTakenMs = dateTakenOrModifiedMs,
            dateModifiedMs = dateModifiedSec * 1000L,
            styleTag = guessStyle().name,
            ocrStatus = OcrStatus.NOT_RUN.name,
        )

        /** Cheap heuristic: screenshot-looking bucket/path. */
        fun guessStyle(): StyleTag =
            if ((relativePath + bucketName).contains("screenshot", ignoreCase = true)) {
                StyleTag.SCREENSHOTISH
            } else {
                StyleTag.UNKNOWN
            }

        companion object {
            private const val NOMEDIA = ".nomedia"

            fun fromCursor(c: Cursor): Row? {
                val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                if (c.isNull(idIdx)) return null
                val takenIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                return Row(
                    id = c.getLong(idIdx),
                    mime = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)) ?: "",
                    isVideo = c.getInt(c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)) ==
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                    sizeBytes = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)),
                    width = c.getInt(c.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)),
                    height = c.getInt(c.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)),
                    bucketId = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)) ?: "",
                    bucketName = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)) ?: "",
                    relativePath = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)) ?: "",
                    displayName = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: "",
                    dateModifiedSec = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)),
                    dateTakenMs = if (takenIdx >= 0 && !c.isNull(takenIdx)) c.getLong(takenIdx) else null,
                )
            }
        }
    }
}

/** Content-affecting fields only: when these change, OCR state is void. */
fun PhotoEntity.fileChanged(other: PhotoEntity): Boolean =
    sizeBytes != other.sizeBytes || dateModifiedMs != other.dateModifiedMs

fun PhotoEntity.metadataChanged(other: PhotoEntity): Boolean =
    bucketId != other.bucketId ||
        bucketName != other.bucketName ||
        relativePath != other.relativePath ||
        displayName != other.displayName ||
        mime != other.mime ||
        width != other.width ||
        height != other.height ||
        dateTakenMs != other.dateTakenMs
