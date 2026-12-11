package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * Last embedding failure for a photo, so a photo the pipeline cannot handle
 * (corrupt file, unsupported codec, repeatedly failing decode) stops being
 * retried on every launch. The row is removed on the next success, invalidated
 * by a photo edit (see [com.pocketgallery.data.embedding.EmbeddingRetry]) and
 * cascades away with the photo.
 */
@Entity(
    tableName = "embedding_failures",
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class EmbeddingFailureEntity(
    @PrimaryKey val photoId: Long,
    /** Human-readable cause, e.g. the validation message or exception class. */
    val message: String,
    /** Consecutive failures; reset by a successful embed. */
    val attempts: Int,
    /** Wall clock of the last attempt, compared with the photo's modified time. */
    val lastAttemptMs: Long,
)
