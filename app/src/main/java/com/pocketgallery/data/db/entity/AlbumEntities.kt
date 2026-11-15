package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A display album. System albums (Camera, Screenshots, ...) mirror MediaStore
 * buckets via [bucketId]; custom albums have `bucketId = null` and their
 * membership lives in [AlbumMemberEntity].
 */
@Entity(
    tableName = "albums",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["bucketId"], unique = true),
    ],
)
data class AlbumEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val isSystem: Boolean,
    /** MediaStore BUCKET_ID for system albums, null for custom albums. */
    val bucketId: String?,
    val createdAtMs: Long,
    /** Archived albums collapse into a separate section in the album list. */
    val archived: Boolean = false,
)

/** Many-to-many membership for custom albums (system albums use bucketId). */
@Entity(
    tableName = "album_members",
    primaryKeys = ["albumId", "photoId"],
    indices = [
        Index("photoId"),
    ],
    foreignKeys = [
        ForeignKey(
            entity = AlbumEntity::class,
            parentColumns = ["id"],
            childColumns = ["albumId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class AlbumMemberEntity(
    val albumId: Long,
    val photoId: Long,
)
