package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.pocketgallery.data.db.entity.PhotoObjectEntity
import com.pocketgallery.data.db.entity.PhotoObjectScanEntity
import com.pocketgallery.data.detection.DetectedObject
import kotlinx.coroutines.flow.Flow

@Dao
abstract class PhotoObjectDao {

    data class LabelMatch(val photoId: Long, val label: String, val score: Float)

    /** Invalidation signal for object-aware search (value is ignored). */
    @Query("SELECT photoId FROM photo_object_scans LIMIT 1")
    abstract fun observeScansChanged(): Flow<Long?>

    @Query("SELECT * FROM photo_object_scans WHERE photoId = :photoId LIMIT 1")
    abstract suspend fun scan(photoId: Long): PhotoObjectScanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertObjects(rows: List<PhotoObjectEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun upsertScan(row: PhotoObjectScanEntity)

    @Query("DELETE FROM photo_objects WHERE photoId = :photoId")
    abstract suspend fun deleteObjectsForPhoto(photoId: Long)

    /** Replaces all detections for [photoId] and marks the scan successful. */
    @Transaction
    open suspend fun replaceForPhoto(
        photoId: Long,
        detectorVersion: String,
        objects: List<DetectedObject>,
        nowMs: Long,
    ) {
        deleteObjectsForPhoto(photoId)
        if (objects.isNotEmpty()) {
            insertObjects(
                objects.map {
                    PhotoObjectEntity(
                        photoId = photoId,
                        label = it.label,
                        confidence = it.confidence,
                        x1 = it.x1,
                        y1 = it.y1,
                        x2 = it.x2,
                        y2 = it.y2,
                        detectorVersion = detectorVersion,
                    )
                },
            )
        }
        upsertScan(
            PhotoObjectScanEntity(
                photoId = photoId,
                detectorVersion = detectorVersion,
                attempts = 0,
                lastAttemptMs = nowMs,
                error = null,
            ),
        )
    }

    /** Drops stale detections for a photo and records a failed attempt. */
    @Transaction
    open suspend fun recordFailure(
        photoId: Long,
        detectorVersion: String,
        message: String,
        nowMs: Long,
    ) {
        deleteObjectsForPhoto(photoId)
        val existing = scan(photoId)
        val attempts = if (existing != null && existing.detectorVersion == detectorVersion) {
            existing.attempts + 1
        } else {
            1
        }
        upsertScan(
            PhotoObjectScanEntity(
                photoId = photoId,
                detectorVersion = detectorVersion,
                attempts = attempts,
                lastAttemptMs = nowMs,
                error = message.take(200),
            ),
        )
    }

    @Query(
        """
        SELECT p.id FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus IN ('DONE', 'WATERMARK_ONLY')
          AND (
              :heavyLines <= 0
              OR (SELECT COUNT(*) FROM ocr_lines l WHERE l.photoId = p.id) < :heavyLines
          )
          AND NOT EXISTS (
              SELECT 1 FROM photo_object_scans s
              WHERE s.photoId = p.id
                AND s.detectorVersion = :detectorVersion
                AND (
                    s.error IS NULL
                    OR (s.attempts >= :maxAttempts AND s.lastAttemptMs >= p.dateModifiedMs)
                )
          )
        ORDER BY p.id DESC
        LIMIT :limit OFFSET :offset
        """,
    )
    abstract suspend fun pendingPhotoIds(
        detectorVersion: String,
        maxAttempts: Int,
        heavyLines: Int,
        limit: Int,
        offset: Int,
    ): List<Long>

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus IN ('DONE', 'WATERMARK_ONLY')
          AND (
              :heavyLines <= 0
              OR (SELECT COUNT(*) FROM ocr_lines l WHERE l.photoId = p.id) < :heavyLines
          )
          AND NOT EXISTS (
              SELECT 1 FROM photo_object_scans s
              WHERE s.photoId = p.id
                AND s.detectorVersion = :detectorVersion
                AND (
                    s.error IS NULL
                    OR (s.attempts >= :maxAttempts AND s.lastAttemptMs >= p.dateModifiedMs)
                )
          )
        """,
    )
    abstract suspend fun pendingCount(detectorVersion: String, maxAttempts: Int, heavyLines: Int): Int

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus IN ('DONE', 'WATERMARK_ONLY')
          AND (
              :heavyLines <= 0
              OR (SELECT COUNT(*) FROM ocr_lines l WHERE l.photoId = p.id) < :heavyLines
          )
          AND NOT EXISTS (
              SELECT 1 FROM photo_object_scans s
              WHERE s.photoId = p.id
                AND s.detectorVersion = :detectorVersion
                AND (
                    s.error IS NULL
                    OR (s.attempts >= :maxAttempts AND s.lastAttemptMs >= p.dateModifiedMs)
                )
          )
        """,
    )
    abstract fun observePendingCount(detectorVersion: String, maxAttempts: Int, heavyLines: Int): Flow<Int>

    /** Images whose OCR pass has not finished (NOT_RUN / RUNNING / FAILED). */
    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus NOT IN ('DONE', 'WATERMARK_ONLY')
        """,
    )
    abstract fun observeNeedsOcrCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus NOT IN ('DONE', 'WATERMARK_ONLY')
        """,
    )
    abstract suspend fun needsOcrCount(): Int

    /** OCR-finished images with little or no text (the automatic scan pool). */
    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus IN ('DONE', 'WATERMARK_ONLY')
          AND (
              :heavyLines <= 0
              OR (SELECT COUNT(*) FROM ocr_lines l WHERE l.photoId = p.id) < :heavyLines
          )
        """,
    )
    abstract fun observeEligibleCount(heavyLines: Int): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus IN ('DONE', 'WATERMARK_ONLY')
          AND (
              :heavyLines <= 0
              OR (SELECT COUNT(*) FROM ocr_lines l WHERE l.photoId = p.id) < :heavyLines
          )
        """,
    )
    abstract suspend fun eligibleCount(heavyLines: Int): Int

    /** OCR-finished heavy-text images automatically skipped by object scans. */
    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus IN ('DONE', 'WATERMARK_ONLY')
          AND :heavyLines > 0
          AND (SELECT COUNT(*) FROM ocr_lines l WHERE l.photoId = p.id) >= :heavyLines
        """,
    )
    abstract fun observeHeavyTextCount(heavyLines: Int): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM photos p
        WHERE p.backupOfPhotoId IS NULL
          AND p.isVideo = 0
          AND p.ocrStatus IN ('DONE', 'WATERMARK_ONLY')
          AND :heavyLines > 0
          AND (SELECT COUNT(*) FROM ocr_lines l WHERE l.photoId = p.id) >= :heavyLines
        """,
    )
    abstract suspend fun heavyTextCount(heavyLines: Int): Int

    @Query("SELECT DISTINCT label FROM photo_objects WHERE detectorVersion = :detectorVersion")
    abstract suspend fun distinctLabels(detectorVersion: String): List<String>

    /** Best confidence per photo for the requested labels, highest first. */
    @Query(
        """
        SELECT photoId, label, MAX(confidence) AS score
        FROM photo_objects
        WHERE detectorVersion = :detectorVersion AND label IN (:labels)
        GROUP BY photoId, label
        ORDER BY score DESC
        LIMIT :limit
        """,
    )
    abstract suspend fun matchLabels(
        labels: List<String>,
        detectorVersion: String,
        limit: Int,
    ): List<LabelMatch>

    @Query("DELETE FROM photo_objects")
    abstract suspend fun clearObjects()

    @Query("DELETE FROM photo_object_scans")
    abstract suspend fun clearScans()

    /** Drops all detections and scan statuses (model reset/replacement). */
    @Transaction
    open suspend fun clearAll() {
        clearObjects()
        clearScans()
    }
}
