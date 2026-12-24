package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One detected object on a photo (YOLO). Box coordinates are normalized to
 * the original image (0..1, top-left origin). Rows are replaced per photo on
 * each successful scan and cascade away with the photo.
 */
@Entity(
    tableName = "photo_objects",
    indices = [Index("photoId"), Index("label"), Index("detectorVersion")],
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PhotoObjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoId: Long,
    val label: String,
    val confidence: Float,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val detectorVersion: String,
)
