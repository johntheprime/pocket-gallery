package com.pocketgallery.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Offline fine-grained canonical shape sidecar per photo
 * (`canonical-hog-v1` + ROI color/texture vector, see
 * [TextureDescriptor.INDEX_VERSION][com.pocketgallery.data.embedding.TextureDescriptor.INDEX_VERSION]).
 *
 * Kept separate from [PhotoEmbeddingEntity] so text-to-image semantic search
 * continues operating on the unmodified 512d MobileCLIP joint embedding space.
 * Vectors are L2-normalized at index time and stored as little-endian float16
 * (128 HOG dims = 256 bytes/photo, 44 texture dims = 88 bytes/photo).
 */
@Entity(
    tableName = "photo_shape_features",
    indices = [Index(value = ["featureVersion", "photoId"])],
    foreignKeys = [
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PhotoShapeFeatureEntity(
    @PrimaryKey val photoId: Long,
    val vector: ByteArray,
    val dim: Int,
    val featureVersion: String,
    val foregroundConfidence: Float,
    /** ROI color/texture descriptor (`roi-color-hsv-v1`), null on pre-upgrade rows. */
    val textureVector: ByteArray? = null,
    @ColumnInfo(defaultValue = "0") val textureDim: Int = 0,
    /**
     * Second-pass CLIP embedding of the foreground ROI (`roi-clip-v1`), null
     * when the photo has no localized foreground or the row predates it.
     */
    val roiVector: ByteArray? = null,
    @ColumnInfo(defaultValue = "0") val roiDim: Int = 0,
    @ColumnInfo(defaultValue = "0") val sourceModifiedMs: Long = 0L,
    @ColumnInfo(defaultValue = "0") val sourceSizeBytes: Long = 0L,
    val indexedAtMs: Long,
)
