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
        "SELECT id FROM photos WHERE backupOfPhotoId IS NULL AND NOT isVideo " +
            "ORDER BY dateTakenMs DESC, id DESC",
    )
    fun observeGalleryIds(): Flow<List<Long>>

    /**
     * One-shot gallery order (ids only): cheap lookup for linking neighbor
     * photos, which then loads only the full rows around the current page.
     */
    @Query(
        "SELECT id FROM photos WHERE backupOfPhotoId IS NULL AND NOT isVideo " +
            "ORDER BY dateTakenMs DESC, id DESC",
    )
    suspend fun galleryIds(): List<Long>

    /** Original copies of compressed photos, for the dedicated album screen. */
    @Query("SELECT id FROM photos WHERE backupOfPhotoId IS NOT NULL ORDER BY dateTakenMs DESC")
    fun observeBackupIds(): Flow<List<Long>>

    @Query("SELECT * FROM photos WHERE id = :id")
    suspend fun byId(id: Long): PhotoEntity?

    @Query("SELECT * FROM photos WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<PhotoEntity>

    /**
     * Lightweight projection for full sync reconciliation (renames, moves,
     * edits and deletions). Even this projection is paged: 10k long paths can
     * still exhaust one CursorWindow.
     */
    @Query(
        "SELECT id, relativePath, displayName, dateModifiedMs, sizeBytes, compressedAtMs, isVideo " +
            "FROM photos ORDER BY id LIMIT :limit OFFSET :offset",
    )
    suspend fun lightRefs(limit: Int, offset: Int): List<LightRef>

    @Query("SELECT DISTINCT bucketId, bucketName FROM photos ORDER BY bucketName COLLATE NOCASE")
    suspend fun distinctBuckets(): List<BucketRef>

    /** Projection POJO for [distinctBuckets]. */
    data class BucketRef(val bucketId: String, val bucketName: String)

    /** Projection POJO for [lightRefs]. */
    data class LightRef(
        val id: Long,
        val relativePath: String,
        val displayName: String,
        val dateModifiedMs: Long,
        val sizeBytes: Long,
        val compressedAtMs: Long? = null,
        val isVideo: Boolean = false,
    )

    /**
     * OCR scan queue ids. A 10k-photo `SELECT *` overflows CursorWindow, so all
     * full-entity batch reads are paged by id and reloaded in 900-row chunks.
     */
    @Query(
        "SELECT id FROM photos WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "AND ocrStatus = 'NOT_RUN' " +
            "ORDER BY dateModifiedMs DESC, dateTakenMs DESC, id DESC LIMIT :limit OFFSET :offset",
    )
    suspend fun pendingOcrIds(limit: Int, offset: Int): List<Long>

    @Query(
        "SELECT COUNT(*) FROM photos WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "AND ocrStatus = 'NOT_RUN'",
    )
    suspend fun pendingOcrCount(): Int

    /**
     * Requeue previously failed images once per cold start (never during a
     * scan) so transient failures and historical engine bugs can recover while
     * a single scan pass never loops over permanent failures.
     */
    @Query(
        "UPDATE photos SET ocrStatus = 'NOT_RUN' WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "AND ocrStatus = 'FAILED'",
    )
    suspend fun requeueFailedOcr(): Int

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

    /** IDs of photos whose OCR status is RUNNING — small query to reset stale state at scan start. */
    @Query("SELECT id FROM photos WHERE ocrStatus = 'RUNNING'")
    suspend fun runningOcrIds(): List<Long>

    @Query(
        "SELECT COUNT(*) FROM photos WHERE NOT isVideo AND backupOfPhotoId IS NULL " +
            "AND ocrStatus = 'NOT_RUN'",
    )
    fun observePendingOcrCount(): Flow<Int>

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

    /** Queue every gallery image for a fresh OCR pass (after changing engine). */
    @Query(
        "UPDATE photos SET ocrStatus = 'NOT_RUN' WHERE NOT isVideo AND backupOfPhotoId IS NULL",
    )
    suspend fun resetOcrStatusForAll(): Int

    @Query("UPDATE photos SET styleTag = :style WHERE id = :id")
    suspend fun setStyle(id: Long, style: String)

    @Query("DELETE FROM photos WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}
