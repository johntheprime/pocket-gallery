package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One recognized text line, post-watermark-filter (only kept lines are
 * persisted). Boxes are in the source image's pixel space — the photo's
 * width/height provide the normalization basis for the detail overlay.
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
    val engineVersion: String,
)
