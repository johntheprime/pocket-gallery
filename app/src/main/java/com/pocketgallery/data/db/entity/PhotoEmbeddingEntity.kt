package com.pocketgallery.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One CLIP image embedding per photo (semantic search / similar pictures).
 * Vectors are L2-normalized at index time; stored as little-endian float16.
 * [sourceModifiedMs] and [sourceSizeBytes] record the photo file version used
 * to compute the vector so edits or rewrites automatically trigger re-indexing.
 */
@Entity(
    tableName = "photo_embeddings",
    indices = [
        Index("modelVersion"),
        Index(value = ["modelVersion", "photoId"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PhotoEmbeddingEntity(
    @PrimaryKey val photoId: Long,
    val vector: ByteArray,
    val dim: Int,
    val modelVersion: String,
    val indexedAtMs: Long,
    @ColumnInfo(defaultValue = "0") val sourceModifiedMs: Long = 0L,
    @ColumnInfo(defaultValue = "0") val sourceSizeBytes: Long = 0L,
)
