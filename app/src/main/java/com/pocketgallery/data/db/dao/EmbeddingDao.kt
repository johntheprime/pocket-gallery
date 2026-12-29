package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.pocketgallery.data.db.entity.EmbeddingFailureEntity
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface EmbeddingDao {
    /** Invalidation signal when semantic vectors change (value is ignored). */
    @Query("SELECT photoId FROM photo_embeddings LIMIT 1")
    fun observeEmbeddingsChanged(): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<PhotoEmbeddingEntity>)

    /** Stores one embedding and clears any parked failure in one transaction. */
    @Transaction
    suspend fun saveEmbedding(row: PhotoEmbeddingEntity) {
        upsertAll(listOf(row))
        clearFailure(row.photoId)
    }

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

    /**
     * Photo ids (non-backup, non-video) missing a current-version embedding and
     * not parked by [maxAttempts] consecutive failures, newest first below
     * [beforeId]. A photo is retried when it was modified after the failed
     * attempt. Keyset pagination avoids the O(n²) rescans of LIMIT/OFFSET.
     */
    @Query(
        """
        SELECT p.id FROM photos p
        WHERE p.id < :beforeId
          AND p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND NOT EXISTS (
              SELECT 1 FROM photo_embeddings e
              WHERE e.photoId = p.id AND e.modelVersion = :modelVersion
          )
          AND NOT EXISTS (
              SELECT 1 FROM embedding_failures f
              WHERE f.photoId = p.id
                AND f.attempts >= :maxAttempts
                AND f.lastAttemptMs >= p.dateModifiedMs
          )
        ORDER BY p.id DESC
        LIMIT :limit
        """,
    )
    suspend fun pendingPhotoIdsBefore(
        modelVersion: String,
        maxAttempts: Int,
        limit: Int,
        beforeId: Long,
    ): List<Long>

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND NOT EXISTS (
              SELECT 1 FROM photo_embeddings e
              WHERE e.photoId = p.id AND e.modelVersion = :modelVersion
          )
          AND NOT EXISTS (
              SELECT 1 FROM embedding_failures f
              WHERE f.photoId = p.id
                AND f.attempts >= :maxAttempts
                AND f.lastAttemptMs >= p.dateModifiedMs
          )
        """,
    )
    suspend fun pendingCount(modelVersion: String, maxAttempts: Int): Int

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND NOT EXISTS (
              SELECT 1 FROM photo_embeddings e
              WHERE e.photoId = p.id AND e.modelVersion = :modelVersion
          )
          AND NOT EXISTS (
              SELECT 1 FROM embedding_failures f
              WHERE f.photoId = p.id
                AND f.attempts >= :maxAttempts
                AND f.lastAttemptMs >= p.dateModifiedMs
          )
        """,
    )
    fun observePendingCount(modelVersion: String, maxAttempts: Int): Flow<Int>

    @Query("DELETE FROM photo_embeddings WHERE photoId NOT IN (SELECT id FROM photos)")
    suspend fun deleteStalePhotoEmbeddings()

    @Query("DELETE FROM photo_embeddings")
    suspend fun clearAll()

    @Query("SELECT * FROM embedding_failures WHERE photoId = :photoId LIMIT 1")
    suspend fun failure(photoId: Long): EmbeddingFailureEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFailure(failure: EmbeddingFailureEntity)

    @Query("DELETE FROM embedding_failures WHERE photoId = :photoId")
    suspend fun clearFailure(photoId: Long)

    @Query("DELETE FROM embedding_failures")
    suspend fun clearAllFailures()

    @Query("SELECT COUNT(*) FROM embedding_failures")
    suspend fun failureCount(): Int
}
