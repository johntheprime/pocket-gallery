package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One CLIP image embedding per photo (semantic search / similar pictures).
 * Vectors are L2-normalized at index time; stored as little-endian float16.
 */
@Entity(
    tableName = "photo_embeddings",
    indices = [Index("modelVersion")],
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
)
