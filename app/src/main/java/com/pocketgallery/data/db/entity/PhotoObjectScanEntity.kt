package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * Per-photo object-detection status so a photo with zero detections still
 * counts as scanned, failures are visible/parked after repeated attempts, and
 * a detector model change invalidates old results without hiding failures.
 */
@Entity(
    tableName = "photo_object_scans",
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PhotoObjectScanEntity(
    @PrimaryKey val photoId: Long,
    val detectorVersion: String,
    val attempts: Int,
    val lastAttemptMs: Long,
    val error: String?,
)
