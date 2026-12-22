package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.pocketgallery.data.db.entity.OcrLineEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface OcrLineDao {
    @Query("SELECT * FROM ocr_lines WHERE photoId = :photoId ORDER BY lineIndex ASC")
    fun observeByPhoto(photoId: Long): Flow<List<OcrLineEntity>>

    @Query("SELECT * FROM ocr_lines WHERE photoId = :photoId ORDER BY lineIndex ASC")
    suspend fun byPhoto(photoId: Long): List<OcrLineEntity>

    @Query("SELECT DISTINCT photoId FROM ocr_lines WHERE photoId IN (:photoIds)")
    suspend fun photoIdsWithLines(photoIds: List<Long>): List<Long>

    /**
     * Line/character counts for every photo that has OCR results. Used by the
     * OCR_TEXT rule condition (scheduled compression of text-heavy photos).
     * SQLite LENGTH() counts Unicode characters, which is what the rule UI
     * promises ("characters", not bytes).
     */
    @Query(
        "SELECT photoId, COUNT(*) AS lineCount, COALESCE(SUM(LENGTH(text)), 0) AS charCount " +
            "FROM ocr_lines GROUP BY photoId",
    )
    suspend fun statsForAll(): List<OcrStatsRow>

    /** Live per-photo OCR line/character stats for default compression picks. */
    @Query(
        "SELECT photoId, COUNT(*) AS lineCount, COALESCE(SUM(LENGTH(text)), 0) AS charCount " +
            "FROM ocr_lines GROUP BY photoId",
    )
    fun observeStats(): Flow<List<OcrStatsRow>>

    data class OcrStatsRow(val photoId: Long, val lineCount: Int, val charCount: Int)

    @Insert
    suspend fun insertAll(lines: List<OcrLineEntity>)

    @Query("DELETE FROM ocr_lines WHERE photoId = :photoId")
    suspend fun deleteByPhoto(photoId: Long)

    @Query("DELETE FROM ocr_lines WHERE photoId IN (:photoIds)")
    suspend fun deleteByPhotos(photoIds: List<Long>)
}
