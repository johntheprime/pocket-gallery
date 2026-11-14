package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.pocketgallery.data.db.entity.PhotoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    /** Grid source: non-archived, newest first; month grouping happens in Kotlin. */
    @Query("SELECT * FROM photos WHERE archived = 0 ORDER BY dateTakenMs DESC, id DESC")
    fun observeGallery(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE archived = 1 ORDER BY dateModifiedMs DESC")
    fun observeArchived(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos WHERE id = :id")
    suspend fun byId(id: Long): PhotoEntity?

    @Query("SELECT * FROM photos WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<PhotoEntity>

    @Query("SELECT * FROM photos")
    suspend fun all(): List<PhotoEntity>

    @Query("SELECT DISTINCT bucketId, bucketName FROM photos ORDER BY bucketName COLLATE NOCASE")
    suspend fun distinctBuckets(): List<BucketRef>

    /** Projection POJO for [distinctBuckets]. */
    data class BucketRef(val bucketId: String, val bucketName: String)

    /** OCR scan queue: images lacking usable OCR results; videos are read-only. */
    @Query("SELECT * FROM photos WHERE NOT isVideo AND ocrStatus IN ('NOT_RUN', 'FAILED') ORDER BY dateModifiedMs DESC")
    suspend fun pendingOcr(): List<PhotoEntity>

    /** Compress candidates, same read-only-video exclusion. */
    @Query("SELECT * FROM photos WHERE NOT isVideo")
    suspend fun allImages(): List<PhotoEntity>

    @Query("SELECT COUNT(*) FROM photos WHERE NOT isVideo AND ocrStatus IN ('NOT_RUN', 'FAILED')")
    fun observePendingOcrCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE archived = 1")
    fun observeArchivedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos")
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

    @Query("UPDATE photos SET archived = :archived WHERE id IN (:ids)")
    suspend fun setArchived(ids: List<Long>, archived: Boolean)

    @Query("DELETE FROM photos WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)
}
