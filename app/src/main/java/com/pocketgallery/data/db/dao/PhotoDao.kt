package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.pocketgallery.data.db.entity.PhotoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    /** Invalidation signal when indexed photos change (value is ignored). */
    @Query("SELECT id FROM photos LIMIT 1")
    fun observePhotosChanged(): Flow<Long?>

    /**
     * Grid source: every library photo (original copies excluded), newest
     * first. Full rows are reloaded in chunks by the repository — a 10k-row
     * `SELECT *` overflows CursorWindow.
     */
    @Query(
        "SELECT id FROM photos WHERE backupOfPhotoId IS NULL " +
            "ORDER BY dateTakenMs DESC, id DESC",
    )
    fun observeGalleryIds(): Flow<List<Long>>

    /** Original copies of compressed photos, for the dedicated album screen. */
    @Query("SELECT id FROM photos WHERE backupOfPhotoId IS NOT NULL ORDER BY dateTakenMs DESC")
    fun observeBackupIds(): Flow<List<Long>>

    @Query("SELECT * FROM photos WHERE originalBackupId = :backupId LIMIT 1")
    suspend fun byOriginalBackupId(backupId: Long): PhotoEntity?

    @Query("SELECT id FROM photos WHERE archived = 1 ORDER BY dateModifiedMs DESC")
    fun observeArchivedIds(): Flow<List<Long>>

    @Query("SELECT * FROM photos WHERE id = :id")
    suspend fun byId(id: Long): PhotoEntity?

    @Query("SELECT * FROM photos WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<PhotoEntity>

    /**
     * Lightweight projection for deletion detection. Even this projection is
     * paged: 10k long paths can still exhaust one CursorWindow.
     */
    @Query("SELECT id, relativePath FROM photos ORDER BY id LIMIT :limit OFFSET :offset")
    suspend fun idAndPaths(limit: Int, offset: Int): List<PathRef>

    @Query("SELECT DISTINCT bucketId, bucketName FROM photos ORDER BY bucketName COLLATE NOCASE")
    suspend fun distinctBuckets(): List<BucketRef>

    /** Projection POJO for [distinctBuckets]. */
    data class BucketRef(val bucketId: String, val bucketName: String)

    /** Projection POJO for [idAndPaths]. */
    data class PathRef(val id: Long, val relativePath: String)

    /**
     * OCR scan queue ids. A 10k-photo `SELECT *` overflows CursorWindow, so all
     * full-entity batch reads are paged by id and reloaded in 900-row chunks.
     */
    @Query(
        "SELECT id FROM photos WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "AND ocrStatus IN ('NOT_RUN', 'FAILED') " +
            "ORDER BY dateModifiedMs DESC, id DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun pendingOcrIds(limit: Int, offset: Int): List<Long>

    @Query(
        "SELECT COUNT(*) FROM photos WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "AND ocrStatus IN ('NOT_RUN', 'FAILED')",
    )
    suspend fun pendingOcrCount(): Int

    @Query(
        "SELECT id FROM photos WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "ORDER BY dateModifiedMs DESC, id DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun allImageIds(limit: Int, offset: Int): List<Long>

    @Query(
        "UPDATE photos SET originalBackupId = :backupId, " +
            "originalBackupSizeBytes = :sizeBytes, originalBackupName = :name " +
            "WHERE id = :photoId",
    )
    suspend fun setOriginalBackup(
        photoId: Long,
        backupId: Long,
        sizeBytes: Long,
        name: String,
    )

    @Query(
        "UPDATE photos SET originalBackupId = NULL, originalBackupSizeBytes = NULL, " +
            "originalBackupName = NULL WHERE id IN (:photoIds)",
    )
    suspend fun clearOriginalBackup(photoIds: List<Long>)

    @Query(
        "SELECT id FROM photos WHERE bucketId = :bucketId ORDER BY dateModifiedMs DESC, id DESC " +
            "LIMIT :limit OFFSET :offset",
    )
    suspend fun photoIdsByBucket(bucketId: String, limit: Int, offset: Int): List<Long>

    /** Lightweight projection for album membership; safe for a 10k-row cursor. */
    @Query("SELECT id, bucketId FROM photos")
    suspend fun idAndBuckets(): List<IdBucketRef>

    data class IdBucketRef(val id: Long, val bucketId: String)

    /** IDs of photos whose OCR status is RUNNING — small query to reset stale state at scan start. */
    @Query("SELECT id FROM photos WHERE ocrStatus = 'RUNNING'")
    suspend fun runningOcrIds(): List<Long>

    @Query(
        "SELECT COUNT(*) FROM photos WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "AND ocrStatus IN ('NOT_RUN', 'FAILED')",
    )
    fun observePendingOcrCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE archived = 1")
    fun observeArchivedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE backupOfPhotoId IS NULL")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT bucketId, COUNT(*) AS count FROM photos GROUP BY bucketId")
    fun observeBucketCounts(): Flow<List<BucketCount>>

    /** Projection POJO for [observeBucketCounts]. */
    data class BucketCount(val bucketId: String, val count: Int)

    @Upsert
    suspend fun upsertAll(photos: List<PhotoEntity>)

    @Query("UPDATE photos SET ocrStatus = :status WHERE id IN (:ids)")
    suspend fun setOcrStatus(ids: List<Long>, status: String)

    @Query("UPDATE photos SET styleTag = :style WHERE id = :id")
    suspend fun setStyle(id: Long, style: String)

    /**
     * Targeted archive update. Captures the pre-archive folder only on the
     * first archive, so re-archiving or a later re-sync cannot overwrite it
     * with the archive folder itself. Full-entity upserts are deliberately not
     * used here: concurrent OCR/compression state must not be reverted.
     */
    @Query(
        """
        UPDATE photos SET archived = :archived,
            originalRelativePath = CASE
                WHEN :archived = 1 AND archived = 0 AND originalRelativePath IS NULL
                    THEN relativePath
                ELSE originalRelativePath
            END
        WHERE id IN (:ids)
        """,
    )
    suspend fun setArchived(ids: List<Long>, archived: Boolean)

    @Query("DELETE FROM photos WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}
