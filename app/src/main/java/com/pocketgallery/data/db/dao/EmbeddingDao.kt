package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.pocketgallery.data.db.entity.EmbeddingFailureEntity
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import com.pocketgallery.data.db.entity.PhotoShapeFeatureEntity
import com.pocketgallery.data.embedding.TextureDescriptor
import kotlinx.coroutines.flow.Flow

@Dao
interface EmbeddingDao {
    /** Invalidation signal when semantic vectors change (value is ignored). */
    @Query("SELECT photoId FROM photo_embeddings LIMIT 1")
    fun observeEmbeddingsChanged(): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<PhotoEmbeddingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShapeFeatures(rows: List<PhotoShapeFeatureEntity>)

    /** Stores one embedding and clears any parked failure in one transaction. */
    @Transaction
    suspend fun saveEmbedding(row: PhotoEmbeddingEntity) {
        upsertAll(listOf(row))
        clearFailure(row.photoId)
    }

    /**
     * Stores both the CLIP embedding and optional canonical shape sidecar and
     * clears any parked failure atomically in one Room transaction.
     */
    @Transaction
    suspend fun saveEmbeddingAndShape(
        row: PhotoEmbeddingEntity,
        shape: PhotoShapeFeatureEntity?,
    ) {
        upsertAll(listOf(row))
        if (shape != null) {
            upsertShapeFeatures(listOf(shape))
        } else {
            // Avoid leaving a stale shape sidecar from a previous version/file behind.
            deleteShapeByPhoto(row.photoId)
        }
        clearFailure(row.photoId)
    }

    @Query("SELECT * FROM photo_embeddings WHERE photoId = :photoId LIMIT 1")
    suspend fun byPhoto(photoId: Long): PhotoEmbeddingEntity?

    @Query("SELECT * FROM photo_shape_features WHERE photoId = :photoId AND featureVersion = :featureVersion LIMIT 1")
    suspend fun shapeByPhoto(
        photoId: Long,
        featureVersion: String = TextureDescriptor.INDEX_VERSION,
    ): PhotoShapeFeatureEntity?

    @Query(
        """
        SELECT s.* FROM photo_shape_features s
        INNER JOIN photos p ON p.id = s.photoId
        WHERE s.featureVersion = :featureVersion
          AND s.photoId IN (:photoIds)
          AND p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND (s.sourceModifiedMs > 0 OR s.sourceSizeBytes > 0)
          AND s.sourceModifiedMs = p.dateModifiedMs
          AND s.sourceSizeBytes = p.sizeBytes
        """,
    )
    suspend fun shapesByPhotoIds(
        photoIds: List<Long>,
        featureVersion: String = TextureDescriptor.INDEX_VERSION,
    ): List<PhotoShapeFeatureEntity>

    /** Paged bulk read — never an unbounded SELECT * (CursorWindow limit). */
    @Query("SELECT * FROM photo_embeddings ORDER BY photoId LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<PhotoEmbeddingEntity>

    /** Paged bulk read for a specific model version. */
    @Query("SELECT * FROM photo_embeddings WHERE modelVersion = :modelVersion ORDER BY photoId LIMIT :limit OFFSET :offset")
    suspend fun pageByModel(modelVersion: String, limit: Int, offset: Int): List<PhotoEmbeddingEntity>

    /**
     * Keyset-paginated read of active gallery embeddings (backups and videos
     * excluded in SQL before top-K scoring, backed by `(modelVersion, photoId)`).
     */
    @Query(
        """
        SELECT e.* FROM photo_embeddings e
        INNER JOIN photos p ON p.id = e.photoId
        WHERE e.modelVersion = :modelVersion
          AND e.photoId > :afterPhotoId
          AND p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND (e.sourceModifiedMs > 0 OR e.sourceSizeBytes > 0)
          AND e.sourceModifiedMs = p.dateModifiedMs
          AND e.sourceSizeBytes = p.sizeBytes
        ORDER BY e.photoId ASC
        LIMIT :limit
        """,
    )
    suspend fun pageActiveByModelAfter(
        modelVersion: String,
        afterPhotoId: Long,
        limit: Int,
    ): List<PhotoEmbeddingEntity>

    @Query("SELECT COUNT(*) FROM photo_embeddings")
    suspend fun totalEmbeddingCount(): Int

    @Query("SELECT COUNT(*) FROM photo_embeddings WHERE modelVersion = :modelVersion")
    suspend fun countForModel(modelVersion: String): Int

    @Query("SELECT photoId FROM photo_embeddings WHERE modelVersion != :modelVersion")
    suspend fun stalePhotoIds(modelVersion: String): List<Long>

    @Query("DELETE FROM photo_embeddings WHERE photoId = :photoId")
    suspend fun deleteByPhoto(photoId: Long)

    @Query("DELETE FROM photo_shape_features WHERE photoId = :photoId")
    suspend fun deleteShapeByPhoto(photoId: Long)

    @Query("DELETE FROM photo_embeddings WHERE photoId IN (:photoIds)")
    suspend fun deleteEmbeddingsByPhotos(photoIds: List<Long>)

    @Query("DELETE FROM photo_shape_features WHERE photoId IN (:photoIds)")
    suspend fun deleteShapesByPhotos(photoIds: List<Long>)

    /** Drops both CLIP and shape rows for edited/replaced photos in one transaction. */
    @Transaction
    suspend fun deleteByPhotos(photoIds: List<Long>) {
        if (photoIds.isEmpty()) return
        deleteEmbeddingsByPhotos(photoIds)
        deleteShapesByPhotos(photoIds)
    }

    /**
     * Photo ids (non-backup, non-video) missing an up-to-date embedding or
     * shape sidecar (including source-file edits) and not parked by
     * [maxAttempts] consecutive failures, newest first below [beforeId].
     */
    @Query(
        """
        SELECT p.id FROM photos p
        WHERE p.id < :beforeId
          AND p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND (
              NOT EXISTS (
                  SELECT 1 FROM photo_embeddings e
                  WHERE e.photoId = p.id
                    AND e.modelVersion = :modelVersion
                    AND (e.sourceModifiedMs > 0 OR e.sourceSizeBytes > 0)
                    AND e.sourceModifiedMs = p.dateModifiedMs
                    AND e.sourceSizeBytes = p.sizeBytes
              )
              OR (
                  :shapeVersion IS NOT NULL
                  AND NOT EXISTS (
                      SELECT 1 FROM photo_shape_features s
                      WHERE s.photoId = p.id
                        AND s.featureVersion = :shapeVersion
                        AND (s.sourceModifiedMs > 0 OR s.sourceSizeBytes > 0)
                        AND s.sourceModifiedMs = p.dateModifiedMs
                        AND s.sourceSizeBytes = p.sizeBytes
                  )
              )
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
        shapeVersion: String?,
    ): List<Long>

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND (
              NOT EXISTS (
                  SELECT 1 FROM photo_embeddings e
                  WHERE e.photoId = p.id
                    AND e.modelVersion = :modelVersion
                    AND (e.sourceModifiedMs > 0 OR e.sourceSizeBytes > 0)
                    AND e.sourceModifiedMs = p.dateModifiedMs
                    AND e.sourceSizeBytes = p.sizeBytes
              )
              OR (
                  :shapeVersion IS NOT NULL
                  AND NOT EXISTS (
                      SELECT 1 FROM photo_shape_features s
                      WHERE s.photoId = p.id
                        AND s.featureVersion = :shapeVersion
                        AND (s.sourceModifiedMs > 0 OR s.sourceSizeBytes > 0)
                        AND s.sourceModifiedMs = p.dateModifiedMs
                        AND s.sourceSizeBytes = p.sizeBytes
                  )
              )
          )
          AND NOT EXISTS (
              SELECT 1 FROM embedding_failures f
              WHERE f.photoId = p.id
                AND f.attempts >= :maxAttempts
                AND f.lastAttemptMs >= p.dateModifiedMs
          )
        """,
    )
    suspend fun pendingCount(
        modelVersion: String,
        maxAttempts: Int,
        shapeVersion: String?,
    ): Int

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND (
              NOT EXISTS (
                  SELECT 1 FROM photo_embeddings e
                  WHERE e.photoId = p.id
                    AND e.modelVersion = :modelVersion
                    AND (e.sourceModifiedMs > 0 OR e.sourceSizeBytes > 0)
                    AND e.sourceModifiedMs = p.dateModifiedMs
                    AND e.sourceSizeBytes = p.sizeBytes
              )
              OR (
                  :shapeVersion IS NOT NULL
                  AND NOT EXISTS (
                      SELECT 1 FROM photo_shape_features s
                      WHERE s.photoId = p.id
                        AND s.featureVersion = :shapeVersion
                        AND (s.sourceModifiedMs > 0 OR s.sourceSizeBytes > 0)
                        AND s.sourceModifiedMs = p.dateModifiedMs
                        AND s.sourceSizeBytes = p.sizeBytes
                  )
              )
          )
          AND NOT EXISTS (
              SELECT 1 FROM embedding_failures f
              WHERE f.photoId = p.id
                AND f.attempts >= :maxAttempts
                AND f.lastAttemptMs >= p.dateModifiedMs
          )
        """,
    )
    fun observePendingCount(
        modelVersion: String,
        maxAttempts: Int,
        shapeVersion: String?,
    ): Flow<Int>

    @Query("DELETE FROM photo_embeddings WHERE photoId NOT IN (SELECT id FROM photos)")
    suspend fun deleteStalePhotoEmbeddings()

    @Query("DELETE FROM photo_shape_features WHERE photoId NOT IN (SELECT id FROM photos)")
    suspend fun deleteStaleShapeFeatures()

    /** Atomically removes orphaned CLIP and shape sidecar rows. */
    @Transaction
    suspend fun deleteStaleRowsAtomically() {
        deleteStalePhotoEmbeddings()
        deleteStaleShapeFeatures()
    }

    @Query("DELETE FROM photo_embeddings")
    suspend fun clearAll()

    @Query("DELETE FROM photo_shape_features")
    suspend fun clearAllShapeFeatures()

    @Query("SELECT * FROM embedding_failures WHERE photoId = :photoId LIMIT 1")
    suspend fun failure(photoId: Long): EmbeddingFailureEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFailure(failure: EmbeddingFailureEntity)

    @Query("DELETE FROM embedding_failures WHERE photoId = :photoId")
    suspend fun clearFailure(photoId: Long)

    @Query("DELETE FROM embedding_failures")
    suspend fun clearAllFailures()

    /** Atomically clears CLIP rows, shape sidecar rows, and parked failures. */
    @Transaction
    suspend fun clearIndexAtomically() {
        clearAll()
        clearAllShapeFeatures()
        clearAllFailures()
    }

    @Query("SELECT COUNT(*) FROM embedding_failures")
    suspend fun failureCount(): Int
}
