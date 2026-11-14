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

    @Insert
    suspend fun insertAll(lines: List<OcrLineEntity>)

    @Query("DELETE FROM ocr_lines WHERE photoId = :photoId")
    suspend fun deleteByPhoto(photoId: Long)

    @Query("DELETE FROM ocr_lines WHERE photoId IN (:photoIds)")
    suspend fun deleteByPhotos(photoIds: List<Long>)
}
