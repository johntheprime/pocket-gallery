package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One recognized text line, post-watermark-filter (only kept lines are
 * persisted).
 *
 * Boxes are NORMALIZED to the original (un-rotated) image orientation as
 * 0..10000 integers (see [com.pocketgallery.data.ocr.BoxNormalizer]), so the
 * detail overlay and future search highlight need no per-photo EXIF logic.
 * `displayRotation` is the photo's EXIF orientation at OCR time; the overlay
 * maps normalized boxes back to displayed space with it.
 *
 * `engineVersion` identifies the engine + filter version that produced the
 * row (e.g. "mlkit-zh-16.0.1/filter-1"), so stale indexes can be lazily
 * re-OCRed when either improves.
 */
@Entity(
    tableName = "ocr_lines",
    indices = [Index("photoId")],
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class OcrLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoId: Long,
    val lineIndex: Int,
    val text: String,
    /** "zh", "en", ... as reported by the engine, null when unknown. */
    val language: String?,
    /** Engine-reported line confidence, 0..1; null when the engine has none. */
    val confidence: Float?,
    val boxLeft: Int,
    val boxTop: Int,
    val boxRight: Int,
    val boxBottom: Int,
    /** EXIF orientation of the photo when OCR ran (0 = unknown/none). */
    val displayRotation: Int = 0,
    val engineVersion: String,
)
