package com.pocketgallery.data

import android.content.Context
import android.app.PendingIntent
import android.provider.MediaStore
import com.pocketgallery.data.db.AppDatabase
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.AlbumMemberEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.Blocklist
import com.pocketgallery.data.media.MediaStoreIndexer
import com.pocketgallery.data.media.MediaStoreRow
import com.pocketgallery.data.media.SyncResult
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * Single entry point for the UI layer (screens expose StateFlows through
 * ViewModels, docs/CONTEXT.md §5). Wraps Room DAOs, the MediaStore indexer
 * and settings; destructive MediaStore operations (delete/overwrite) land
 * here in phases 2 and 4.
 */
class GalleryRepository(
    private val context: Context,
    private val db: AppDatabase,
    val settings: SettingsStore,
) {
    private val photoDao = db.photoDao()
    private val albumDao = db.albumDao()
    private val ruleDao = db.ruleDao()
    private val searchDao = db.searchDao()
    private val docWriter = SearchDocWriter(photoDao, albumDao, searchDao)

    private val indexer by lazy {
        MediaStoreIndexer(context, photoDao, albumDao, db.ocrLineDao(), searchDao, settings)
    }

    // --- indexing ---------------------------------------------------------

    suspend fun syncMediaStore(): SyncResult = indexer.sync()

    /** Strong refresh: reset the incremental checkpoint and rescan everything. */
    suspend fun fullRescan(): SyncResult {
        settings.saveIndexState(
            com.pocketgallery.data.settings.IndexState(maxIdSeen = 0, maxModifiedSec = 0),
        )
        return indexer.sync()
    }

    // --- gallery ----------------------------------------------------------

    fun observeGallery(): Flow<List<PhotoEntity>> = photoDao.observeGallery()

    fun observePhoto(id: Long): Flow<PhotoEntity?> =
        kotlinx.coroutines.flow.flow {
            emit(photoDao.byId(id))
        }

    suspend fun photo(id: Long): PhotoEntity? = photoDao.byId(id)

    /** Full-text search over OCR text, filenames and album names. */
    suspend fun search(query: String): List<PhotoEntity> {
        val match = com.pocketgallery.data.search.SearchQuery.match(query) ?: return emptyList()
        val ids = searchDao.photoIdsMatching(match)
        return photos(ids).sortedByDescending { it.dateTakenMs }
    }

    suspend fun photos(ids: List<Long>): List<PhotoEntity> {
        if (ids.isEmpty()) return emptyList()
        // A Room `WHERE id IN (...)` query does not preserve argument order;
        // callers (album list, detail pager) rely on it, so re-sort here.
        val byId = ids.chunked(900)
            .flatMap { photoDao.byIds(it) }
            .associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    fun observeArchived(): Flow<List<PhotoEntity>> = photoDao.observeArchived()

    /** OCR queue size, used by the automatic-scan trigger and the top bar. */
    suspend fun pendingOcrCount(): Int = photoDao.pendingOcr().size

    fun observePendingOcrCount(): Flow<Int> = photoDao.observePendingOcrCount()

    fun observeCounts(): Flow<Pair<Int, Int>> =
        kotlinx.coroutines.flow.combine(
            photoDao.observeTotalCount(),
            photoDao.observeArchivedCount(),
        ) { total, archived -> total to archived }

    suspend fun setArchived(ids: List<Long>, archived: Boolean) {
        photoDao.setArchived(ids, archived)
    }

    /**
     * OS-trash delete (locked decision): builds the system trash request; the
     * UI launches its IntentSender — the system either deletes silently
     * (MANAGE_MEDIA granted) or shows its own confirm dialog. Rows leave the
     * grid on the next sync's deletion pass.
     */
    suspend fun prepareTrash(ids: List<Long>): PendingIntent = withContext(Dispatchers.IO) {
        val uris = mediaUris(ids)
        MediaStore.createTrashRequest(context.contentResolver, uris, true)
    }

    /**
     * One system consent for writing into these MediaStore items. The UI
     * launches the returned intent sender; write access lasts for that batch.
     * With MANAGE_MEDIA + ACCESS_MEDIA_LOCATION this is granted silently.
     */
    suspend fun prepareWrite(ids: List<Long>): PendingIntent = withContext(Dispatchers.IO) {
        val uris = mediaUris(ids)
        MediaStore.createWriteRequest(context.contentResolver, uris)
    }

    /**
     * Request targets must be image/video collection URIs. `MediaStore.Files`
     * ids are rejected for trash/write consent ("All requested items must be
     * media items"), so look up each row's media type first.
     */
    private suspend fun mediaUris(ids: List<Long>): List<android.net.Uri> {
        val uris = photos(ids).map { MediaStoreRow.itemUri(it.isVideo, it.id) }
        require(uris.isNotEmpty()) { "No media items in request" }
        return uris
    }

    // --- albums -----------------------------------------------------------

    fun observeAlbums(): Flow<List<AlbumEntity>> = albumDao.observeAll()

    suspend fun album(albumId: Long): AlbumEntity? = albumDao.byId(albumId)

    /**
     * photoId → every album id it belongs to: explicit custom-album members
     * PLUS the implicit bucket album for system albums.
     */
    suspend fun albumMembershipMap(): Map<Long, Set<Long>> {
        val memberships = HashMap<Long, MutableSet<Long>>()
        for (member in albumDao.allMembers()) {
            memberships.getOrPut(member.photoId) { mutableSetOf() }.add(member.albumId)
        }
        val systemByBucket = albumDao.systemAlbums()
            .mapNotNull { a -> a.bucketId?.let { it to a.id } }
            .toMap()
        for (photo in photoDao.all()) {
            systemByBucket[photo.bucketId]?.let { albumId ->
                memberships.getOrPut(photo.id) { mutableSetOf() }.add(albumId)
            }
        }
        return memberships
    }

    suspend fun albumPhotos(albumId: Long): List<PhotoEntity> {
        val system = albumDao.byId(albumId)?.takeIf { it.isSystem }
        return if (system?.bucketId != null) {
            // System albums are buckets — full scans are cheap for these.
            photoDao.all().filter { it.bucketId == system.bucketId }
        } else {
            val ids = albumDao.memberPhotoIds(albumId)
            photos(ids)
        }
    }

    /** Create a custom album; returns null when the name is taken. */
    suspend fun createCustomAlbum(name: String): Long? {
        if (name.isBlank() || albumDao.byName(name.trim()) != null) return null
        return albumDao.insert(
            AlbumEntity(
                name = name.trim(),
                isSystem = false,
                bucketId = null,
                createdAtMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun deleteCustomAlbum(albumId: Long) {
        val album = albumDao.byId(albumId) ?: return
        if (!album.isSystem) albumDao.deleteById(albumId)
    }

    suspend fun setAlbumArchived(albumId: Long, archived: Boolean) {
        albumDao.setArchived(albumId, archived)
    }

    /** Add photos to a custom album and keep their search docs in step. */
    suspend fun addToAlbum(albumId: Long, photoIds: List<Long>): Boolean {
        val album = albumDao.byId(albumId) ?: return false
        if (album.isSystem) return false // system albums mirror buckets; membership is implicit
        albumDao.insertMembers(photoIds.map { AlbumMemberEntity(albumId, it) })
        reindexAlbumDocs(photoIds)
        return true
    }

    suspend fun removeFromAlbum(albumId: Long, photoIds: List<Long>) {
        albumDao.removeMembers(albumId, photoIds)
        reindexAlbumDocs(photoIds)
    }

    private suspend fun reindexAlbumDocs(photoIds: List<Long>) {
        docWriter.reindexGalleryDocs(photos(photoIds))
    }

    // --- rules (phase 4) ---------------------------------------------------

    fun observeRules(): Flow<List<com.pocketgallery.data.db.entity.RuleEntity>> = ruleDao.observeAll()

    suspend fun rules(): List<com.pocketgallery.data.db.entity.RuleEntity> = ruleDao.all()

    suspend fun saveRule(rule: com.pocketgallery.data.db.entity.RuleEntity): Long = ruleDao.upsert(rule)

    suspend fun deleteRule(ruleId: Long) = ruleDao.deleteById(ruleId)

    /** Rule scope: every indexed image (videos are read-only). */
    suspend fun imagesForRules(): List<PhotoEntity> = photoDao.allImages()

    // --- settings ---------------------------------------------------------

    fun observeBlocklist(): Flow<Set<String>> = settings.blocklist

    /**
     * Persists the blocklist and forces a full resync so previously blocked
     * rows (whose _ID/DATE_MODIFIED never change) re-enter the incremental
     * window.
     */
    suspend fun setBlocklist(entries: Set<String>) {
        val normalized = entries.mapNotNull { e ->
            Blocklist.normalize(e).takeIf { it.isNotBlank() }
        }.toSet()
        settings.setBlocklist(normalized)
        settings.saveIndexState(
            com.pocketgallery.data.settings.IndexState(maxIdSeen = 0, maxModifiedSec = 0),
        )
    }
}
