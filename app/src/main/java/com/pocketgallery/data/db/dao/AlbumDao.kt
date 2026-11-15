package com.pocketgallery.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.AlbumMemberEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AlbumDao {
    @Query("SELECT * FROM albums ORDER BY isSystem DESC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AlbumEntity>>

    @Query("SELECT * FROM albums WHERE id = :id")
    suspend fun byId(id: Long): AlbumEntity?

    @Query("SELECT * FROM albums")
    suspend fun all(): List<AlbumEntity>

    @Query("SELECT * FROM albums WHERE name = :name LIMIT 1")
    suspend fun byName(name: String): AlbumEntity?

    @Query("SELECT * FROM albums WHERE bucketId = :bucketId LIMIT 1")
    suspend fun systemByBucket(bucketId: String): AlbumEntity?

    @Query("SELECT * FROM albums WHERE isSystem = 1")
    suspend fun systemAlbums(): List<AlbumEntity>

    @Insert
    suspend fun insert(album: AlbumEntity): Long

    @Update
    suspend fun update(album: AlbumEntity)

    @Query("UPDATE albums SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("DELETE FROM albums WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT photoId FROM album_members WHERE albumId = :albumId")
    suspend fun memberPhotoIds(albumId: Long): List<Long>

    @Query("SELECT albumId, COUNT(*) AS count FROM album_members GROUP BY albumId")
    fun observeMemberCounts(): Flow<List<AlbumCount>>

    /** Projection POJO for [observeMemberCounts]. */
    data class AlbumCount(val albumId: Long, val count: Int)

    @Query("SELECT * FROM album_members WHERE photoId = :photoId")
    suspend fun membershipsOf(photoId: Long): List<AlbumMemberEntity>

    @Query("SELECT * FROM album_members")
    suspend fun allMembers(): List<AlbumMemberEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMembers(members: List<AlbumMemberEntity>)

    @Query("DELETE FROM album_members WHERE albumId = :albumId AND photoId IN (:photoIds)")
    suspend fun removeMembers(albumId: Long, photoIds: List<Long>)
}
