package com.pocketgallery.data

import android.content.Context
import android.app.PendingIntent
import android.provider.MediaStore
import com.pocketgallery.data.db.AppDatabase
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.AlbumMemberEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.ArchiveAlbum
import com.pocketgallery.data.media.Blocklist
import com.pocketgallery.data.media.MediaStoreIndexer
import com.pocketgallery.data.media.MediaStoreRow
import com.pocketgallery.data.media.SyncResult
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Single entry point for the UI layer (screens expose StateFlows through
 * ViewModels, docs/CONTEXT.md §5). Wraps Room DAOs, the MediaStore indexer
 * and settings; MediaStore writes (in-place compression, archive moves) land
 * here. The app has no photo-delete operation.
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

    /**
     * Observe ids, then reload full rows in 900-row chunks. A single
     * `SELECT *` over 10k photos overflows CursorWindow at ~1,600 rows; OCR
     * updates invalidate this flow continuously, which made the old query
     * crash repeatedly during a scan.
     */
    fun observeGallery(): Flow<List<PhotoEntity>> =
        photoDao.observeGalleryIds()
            // OCR writes photos.ocrStatus for every photo, which invalidates
            // this flow. The id list is unchanged in that case, so skip the
            // expensive full-row reload and the UI re-emission.
            .distinctUntilChanged()
            .map { photos(it) }

    fun observePhoto(id: Long): Flow<PhotoEntity?> =
        kotlinx.coroutines.flow.flow {
            emit(photoDao.byId(id))
        }

    suspend fun photo(id: Long): PhotoEntity? = photoDao.byId(id)

    /** Full-text search over OCR text, filenames and album names. */
    suspend fun search(query: String): List<PhotoEntity> {
        val match = com.pocketgallery.data.search.SearchQuery.match(query) ?: return emptyList()
        val ids = searchDao.photoIdsMatching(match)
        return photos(ids)
            .filter { it.backupOfPhotoId == null }
            .sortedByDescending { it.dateTakenMs }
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

    fun observeArchived(): Flow<List<PhotoEntity>> =
        photoDao.observeArchivedIds()
            .distinctUntilChanged()
            .map { photos(it) }

    /** Original copies of compressed photos, shown only in the originals album. */
    fun observeOriginalBackups(): Flow<List<PhotoEntity>> =
        photoDao.observeBackupIds()
            .distinctUntilChanged()
            .map { photos(it) }

    /** OCR queue size, used by the automatic-scan trigger and the top bar. */
    suspend fun pendingOcrCount(): Int = photoDao.pendingOcrCount()

    fun observePendingOcrCount(): Flow<Int> = photoDao.observePendingOcrCount()

    fun observeCounts(): Flow<Pair<Int, Int>> =
        kotlinx.coroutines.flow.combine(
            photoDao.observeTotalCount(),
            photoDao.observeArchivedCount(),
        ) { total, archived -> total to archived }

    /** Outcome of an archive/unarchive request; `failed` counts MediaStore sync failures. */
    data class ArchiveResult(
        val updated: Int = 0,
        val synced: Int = 0,
        val failed: Int = 0,
    )

    /**
     * Archive/unarchive photos: flips the Room `archived` flag first, then
     * best-effort relocates each photo into / out of the system archive album.
     * The Room update is targeted (no full-row upsert), so concurrent OCR or
     * compression state cannot be reverted. Every failure is reported in the
     * result instead of throwing into the UI.
     */
    suspend fun setArchived(ids: List<Long>, archived: Boolean): ArchiveResult =
        withContext(Dispatchers.IO) {
            val unique = ids.distinct()
            if (unique.isEmpty()) return@withContext ArchiveResult()

            val photos = try {
                unique.chunked(DB_CHUNK).flatMap { photoDao.byIds(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext ArchiveResult()
            }
            if (photos.isEmpty()) return@withContext ArchiveResult()

            var updated = 0
            val updatedPhotos = ArrayList<PhotoEntity>(photos.size)
            for (chunk in photos.chunked(DB_CHUNK)) {
                ensureActive()
                try {
                    photoDao.setArchived(chunk.map { it.id }, archived)
                    updated += chunk.size
                    updatedPhotos.addAll(chunk)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // One bad chunk must not abort the rest of the batch.
                }
            }
            if (updatedPhotos.isEmpty()) return@withContext ArchiveResult(updated = 0)

            val albumDir = try {
                ArchiveAlbum.archiveDir(resolveArchiveAlbumName())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ArchiveAlbum.archiveDir(ArchiveAlbum.DEFAULT_ARCHIVE_ALBUM)
            }
            val resolver = context.contentResolver
            var synced = 0
            var failed = 0
            for (photo in updatedPhotos) {
                ensureActive()
                // Videos are read-only in this app: flip the filter flag but
                // never relocate their MediaStore rows.
                if (photo.isVideo) {
                    synced++
                    continue
                }
                val target = try {
                    ArchiveAlbum.relocationTarget(photo, albumDir, archived)
                } catch (e: Exception) {
                    null
                }
                // null means no move is needed (already in place / legacy row).
                if (target == null) {
                    synced++
                    continue
                }
                val ok = try {
                    ArchiveAlbum.relocate(resolver, photo, target)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (ok) synced++ else failed++
            }
            ArchiveResult(updated, synced, failed)
        }

    /** Resolves (and persists on first use) the archive album directory name. */
    private suspend fun resolveArchiveAlbumName(): String {
        settings.archiveAlbumNamePersisted()?.takeIf { it.isNotBlank() }?.let { return it }
        // Query MediaStore as well as the Room index: an album can exist with
        // no photo currently indexed, and bucket names are case-insensitive.
        val existing = ArchiveAlbum.systemBuckets(context.contentResolver) +
            photoDao.distinctBuckets().map { it.bucketName }
        val name = ArchiveAlbum.resolveName(existing)
        try {
            settings.setArchiveAlbumName(name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A settings write failure must not block archiving.
        }
        return name
    }

    private companion object {
        const val DB_CHUNK = 900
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
     * ids are rejected for write consent ("All requested items must be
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
        for (photo in photoDao.idAndBuckets()) {
            systemByBucket[photo.bucketId]?.let { albumId ->
                memberships.getOrPut(photo.id) { mutableSetOf() }.add(albumId)
            }
        }
        return memberships
    }

    suspend fun albumPhotos(albumId: Long): List<PhotoEntity> {
        val system = albumDao.byId(albumId)?.takeIf { it.isSystem }
        return if (system?.bucketId != null) {
            // A bucket album can hold >10k photos; page the ids instead of
            // loading a single full-row cursor that would overflow CursorWindow.
            val bucket = system.bucketId
            photos(PagedIds.load { limit, offset ->
                photoDao.photoIdsByBucket(bucket, limit, offset)
            })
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
    suspend fun imagesForRules(): List<PhotoEntity> = photos(
        PagedIds.load { limit, offset -> photoDao.allImageIds(limit, offset) },
    )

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
