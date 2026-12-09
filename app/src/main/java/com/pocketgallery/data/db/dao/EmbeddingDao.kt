package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<PhotoEmbeddingEntity>)

    @Query("SELECT * FROM photo_embeddings WHERE photoId = :photoId LIMIT 1")
    suspend fun byPhoto(photoId: Long): PhotoEmbeddingEntity?

    /** Paged bulk read — never an unbounded SELECT * (CursorWindow limit). */
    @Query("SELECT * FROM photo_embeddings ORDER BY photoId LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<PhotoEmbeddingEntity>

    /** Paged bulk read for a specific model version. */
    @Query("SELECT * FROM photo_embeddings WHERE modelVersion = :modelVersion ORDER BY photoId LIMIT :limit OFFSET :offset")
    suspend fun pageByModel(modelVersion: String, limit: Int, offset: Int): List<PhotoEmbeddingEntity>

    @Query("SELECT COUNT(*) FROM photo_embeddings WHERE modelVersion = :modelVersion")
    suspend fun countForModel(modelVersion: String): Int

    @Query("SELECT photoId FROM photo_embeddings WHERE modelVersion != :modelVersion")
    suspend fun stalePhotoIds(modelVersion: String): List<Long>

    @Query("DELETE FROM photo_embeddings WHERE photoId = :photoId")
    suspend fun deleteByPhoto(photoId: Long)

    /** Photo ids (non-backup, non-video) missing a current-version embedding. */
    @Query(
        """
        SELECT p.id FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND NOT EXISTS (
              SELECT 1 FROM photo_embeddings e
              WHERE e.photoId = p.id AND e.modelVersion = :modelVersion
          )
        ORDER BY p.id DESC
        LIMIT :limit OFFSET :offset
        """,
    )
    suspend fun pendingPhotoIds(modelVersion: String, limit: Int, offset: Int): List<Long>

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND NOT EXISTS (
              SELECT 1 FROM photo_embeddings e
              WHERE e.photoId = p.id AND e.modelVersion = :modelVersion
          )
        """,
    )
    suspend fun pendingCount(modelVersion: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND NOT EXISTS (
              SELECT 1 FROM photo_embeddings e
              WHERE e.photoId = p.id AND e.modelVersion = :modelVersion
          )
        """,
    )
    fun observePendingCount(modelVersion: String): Flow<Int>

    @Query("DELETE FROM photo_embeddings WHERE photoId NOT IN (SELECT id FROM photos)")
    suspend fun deleteStalePhotoEmbeddings()

    @Query("DELETE FROM photo_embeddings")
    suspend fun clearAll()
}
