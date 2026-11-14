package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.pocketgallery.data.db.dao.SearchDao.FtsRow
import com.pocketgallery.data.db.entity.SearchDocEntity

@Dao
interface SearchDao {
    /** rowid of an FTS hit = id of the backing [SearchDocEntity] row. */
    data class FtsRow(val rowid: Long)

    /** Projection POJO — avoids partial [SearchDocEntity] instantiation. */
    data class DocRef(val id: Long, val photoId: Long, val kind: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocs(docs: List<SearchDocEntity>)

    @Query("DELETE FROM search_doc WHERE photoId = :photoId AND kind = :kind")
    suspend fun deleteDocs(photoId: Long, kind: String)

    @Query("DELETE FROM search_doc WHERE photoId IN (:photoIds)")
    suspend fun deleteDocsForPhotos(photoIds: List<Long>)

    @Query("DELETE FROM search_doc WHERE photoId IN (:photoIds) AND kind = :kind")
    suspend fun deleteDocsForPhotos(photoIds: List<Long>, kind: String)

    @Query("SELECT id, photoId, kind FROM search_doc WHERE id IN (:rowids)")
    suspend fun docsByRowids(rowids: List<Long>): List<DocRef>

    @Query("SELECT rowid FROM search_index WHERE search_index MATCH :matchQuery")
    suspend fun matchRowids(matchQuery: String): List<FtsRow>

    /** Convenience for phase 5: FTS hit → photo ids. */
    suspend fun photoIdsMatching(matchQuery: String): List<Long> =
        matchRowids(matchQuery)
            .map { it.rowid }
            .chunked(900)
            .flatMap { docsByRowids(it).map { doc -> doc.photoId } }
            .distinct()
}
