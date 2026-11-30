package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.model.StyleTag

/**
 * One row per MediaStore item (image or read-only video).
 * Primary key is MediaStore's `_ID`, so the row lifecycle tracks the file.
 *
 * Dates are stored in epoch milliseconds everywhere:
 * `dateModifiedMs` = MediaStore DATE_MODIFIED (seconds) * 1000,
 * `dateTakenMs` = DATE_TAKEN (ms) with DATE_MODIFIED as fallback.
 */
@Entity(
    tableName = "photos",
    indices = [
        Index("bucketId"),
        Index("dateTakenMs"),
        Index("dateModifiedMs"),
        Index("ocrStatus"),
        Index("archived"),
        Index("backupOfPhotoId"),
        Index("originalBackupId"),
    ],
)
data class PhotoEntity(
    @PrimaryKey val id: Long,
    val bucketId: String,
    val bucketName: String,
    val relativePath: String,
    val displayName: String,
    val mime: String,
    val isVideo: Boolean,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dateTakenMs: Long,
    val dateModifiedMs: Long,
    /** [StyleTag.name]; refined by the OCR pipeline. */
    val styleTag: String = StyleTag.UNKNOWN.name,
    /** [OcrStatus.name]; photos start NOT_RUN, videos stay NOT_RUN forever. */
    val ocrStatus: String = OcrStatus.NOT_RUN.name,
    /** Mirrors the system archive album; archived photos are filtered out of the grid. */
    val archived: Boolean = false,
    /** Epoch ms of the last in-place compression, null = original. */
    val compressedAtMs: Long? = null,
    /** Size before the first compression (for savings), null = not compressed. */
    val originalSizeBytes: Long? = null,
    /**
     * DATE_TAKEN before the first compression. MediaProvider may reset the
     * file's DATE_TAKEN on an in-place overwrite (to the write time), so this
     * keeps the real capture date for display/grouping; null = not compressed.
     */
    val originalDateTakenMs: Long? = null,
    /** Folder the photo lived in before being archived into the system album, so unarchive can move it back. */
    val originalRelativePath: String? = null,
    /** MediaStore id of the original copy kept in the originals album, null = none. */
    val originalBackupId: Long? = null,
    /** Size of the kept original copy. */
    val originalBackupSizeBytes: Long? = null,
    /** Display name of the kept original copy. */
    val originalBackupName: String? = null,
    /** Set on an original-copy row: the compressed photo it belongs to. */
    val backupOfPhotoId: Long? = null,
)
