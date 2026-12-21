package com.pocketgallery.data

import android.content.Context
import android.app.PendingIntent
import android.provider.MediaStore
import com.pocketgallery.data.db.AppDatabase
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.AlbumMemberEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.embedding.EmbeddingEngine
import com.pocketgallery.data.embedding.EmbeddingRetry
import com.pocketgallery.data.embedding.OnnxEmbeddingEngine
import com.pocketgallery.data.embedding.VectorMath
import com.pocketgallery.data.media.ArchiveAlbum
import com.pocketgallery.data.media.Blocklist
import com.pocketgallery.data.media.MediaStoreIndexer
import com.pocketgallery.data.media.MediaStoreRow
import com.pocketgallery.data.media.SyncResult
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.search.SearchQuery
import com.pocketgallery.data.search.SearchSections
import com.pocketgallery.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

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
    private val embeddingEngine: EmbeddingEngine? = null,
) {
    private val photoDao = db.photoDao()
    private val albumDao = db.albumDao()
    private val ruleDao = db.ruleDao()
    private val searchDao = db.searchDao()
    private val embeddingDao = db.embeddingDao()
    private val docWriter = SearchDocWriter(photoDao, albumDao, searchDao)

    private val indexer by lazy {
        MediaStoreIndexer(context, photoDao, albumDao, db.ocrLineDao(), searchDao, settings)
    }

    // --- indexing ---------------------------------------------------------

    private val activeSyncs = AtomicInteger(0)
    private val _syncing = MutableStateFlow(false)

    /** True while a MediaStore → Room sync is running from any caller. */
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private suspend fun trackSync(block: suspend () -> SyncResult): SyncResult {
        activeSyncs.incrementAndGet()
        _syncing.value = true
        return try {
            block()
        } finally {
            if (activeSyncs.decrementAndGet() == 0) _syncing.value = false
        }
    }

    suspend fun syncMediaStore(): SyncResult = trackSync { indexer.sync() }

    /** Strong refresh: reset the incremental checkpoint and rescan everything. */
    suspend fun fullRescan(): SyncResult = trackSync {
        settings.saveIndexState(
            com.pocketgallery.data.settings.IndexState(maxIdSeen = 0, maxModifiedSec = 0),
        )
        indexer.sync()
    }

    /**
     * Emits whenever the tables feeding search change (`photos`, `search_doc`,
     * `photo_embeddings`). The initial snapshot is dropped so collectors only
     * react to actual index writes. Search uses this to keep results live while
     * indexing, OCR or embedding builds are still running.
     */
    fun observeSearchIndexChanges(): Flow<Unit> = combine(
        photoDao.observePhotosChanged(),
        searchDao.observeSearchDocsChanged(),
        embeddingDao.observeEmbeddingsChanged(),
    ) { _, _, _ -> Unit }.drop(1)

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
        val match = SearchQuery.match(query) ?: return emptyList()
        val ids = searchDao.photoIdsMatching(match)
        return photos(ids)
            .filter { it.backupOfPhotoId == null }
            .sortedByDescending { it.dateTakenMs }
    }

    /**
     * Exact (FTS) and semantic-only (CLIP text->image) search results, kept
     * apart so the UI can show what actually matched in the text. A photo that
     * matched lexically stays in [FusedSearchResults.exact] even when its
     * embedding also scores well.
     *
     * Falls back to FTS-only when the embedding engine/index is unavailable or
     * the query uses a script the bundled tokenizer cannot encode.
     */
    suspend fun searchFused(query: String): FusedSearchResults {
        val exact = search(query)
        val lexicalOnly = FusedSearchResults(exact = exact)
        // Han queries are mapped to English concepts before embedding; queries
        // with no recognised concept (or kana/Hangul) stay lexical.
        val semanticText = SearchQuery.semanticText(query) ?: return lexicalOnly
        val engine = embeddingEngine ?: return lexicalOnly
        if (!engine.isAvailable()) return lexicalOnly
        val semantic = semanticPhotoIds(semanticText, engine) ?: return lexicalOnly
        if (semantic.isEmpty()) return lexicalOnly

        // Semantic hits are already score-descending; drop the photos the text
        // search found (they are listed above) and any duplicate ids.
        val relatedIds = SearchSections.relatedIds(
            exactIds = exact.mapTo(HashSet(exact.size)) { it.id },
            semanticIds = semantic.map { it.id },
        )
        if (relatedIds.isEmpty()) return lexicalOnly
        // Room's IN query does not preserve order; rebuild in score order and
        // keep each photo's cosine so the grid can show it.
        val scoreById = semantic.associate { it.id to it.score }
        val byId = photos(relatedIds).associateBy { it.id }
        val related = relatedIds.mapNotNull { id ->
            val photo = byId[id]?.takeIf { it.backupOfPhotoId == null } ?: return@mapNotNull null
            SimilarPhoto(photo, scoreById[id] ?: 0f)
        }
        if (related.isEmpty()) return lexicalOnly
        return FusedSearchResults(exact = exact, related = related)
    }

    /**
     * Two search result sets: photos whose text/filename/album matched, and
     * photos that only the semantic half ranked (with their cosine scores).
     * `all` is the viewer order.
     */
    data class FusedSearchResults(
        val exact: List<PhotoEntity> = emptyList(),
        val related: List<SimilarPhoto> = emptyList(),
    ) {
        val all: List<PhotoEntity> get() = exact + related.map { it.photo }
        val isEmpty: Boolean get() = exact.isEmpty() && related.isEmpty()
    }

    private suspend fun semanticPhotoIds(query: String, engine: EmbeddingEngine): List<VectorMath.ScoredId>? =
        withContext(Dispatchers.IO) {
            val text = runCatching { engine.embedText(query) }.getOrNull() ?: return@withContext null
            val queryVec = VectorMath.normalize(text.vector)
            val allIds = ArrayList<Long>(1024)
            val allVectors = ArrayList<FloatArray>(1024)
            var offset = 0
            while (true) {
                val page = embeddingDao.pageByModel(engine.modelVersion, PagedIds.PAGE_SIZE, offset)
                if (page.isEmpty()) break
                for (row in page) {
                    if (row.dim != queryVec.size) continue
                    val vector = VectorMath.decodeFloat16(row.vector)
                    if (!VectorMath.isUsableImageEmbedding(vector)) continue
                    allIds.add(row.photoId)
                    allVectors.add(VectorMath.normalize(vector))
                }
                offset += page.size
                if (page.size < PagedIds.PAGE_SIZE) break
            }
            if (allIds.isEmpty()) return@withContext emptyList()
            VectorMath.topK(
                query = queryVec,
                ids = allIds.toLongArray(),
                vectors = allVectors.toTypedArray(),
                k = SEMANTIC_TOP_K,
                minScore = SEMANTIC_MIN_SCORE,
            )
        }

    data class SimilarPhoto(val photo: PhotoEntity, val score: Float)

    /** Find photos visually similar to [photoId] (CLIP image embedding). */
    suspend fun similarPhotos(
        photoId: Long,
        limit: Int = 20,
        minScore: Float = SIMILAR_MIN_SCORE,
        relativeMin: Float = SIMILAR_RELATIVE_MIN,
    ): List<SimilarPhoto> {
        val engine = embeddingEngine ?: return emptyList()
        if (!engine.isAvailable()) return emptyList()
        val cachedVec = embeddingDao.byPhoto(photoId)
            ?.takeIf { it.modelVersion == engine.modelVersion && it.dim == engine.dim }
            ?.let { row ->
                VectorMath.decodeFloat16(row.vector).takeIf { VectorMath.isUsableImageEmbedding(it) }
            }
        val sourceVec = if (cachedVec != null) {
            VectorMath.normalize(cachedVec)
        } else {
            // Missing or degenerate row (a numeric blow-up can leave a one-hot
            // vector that matches only other broken rows): recompute and cache.
            val photo = photoDao.byId(photoId) ?: return emptyList()
            val result = runCatching {
                engine.embedImage(context, contentUri(photo))
            }.getOrNull() ?: return emptyList()
            val normalized = VectorMath.normalize(result.vector)
            runCatching {
                embeddingDao.upsertAll(
                    listOf(
                        com.pocketgallery.data.db.entity.PhotoEmbeddingEntity(
                            photoId = photoId,
                            vector = VectorMath.encodeFloat16(normalized),
                            dim = result.dim,
                            modelVersion = result.modelVersion,
                            indexedAtMs = System.currentTimeMillis(),
                        ),
                    ),
                )
            }
            normalized
        }
        val allIds = ArrayList<Long>(1024)
        val allVectors = ArrayList<FloatArray>(1024)
        var offset = 0
        while (true) {
            val page = embeddingDao.pageByModel(engine.modelVersion, PagedIds.PAGE_SIZE, offset)
            if (page.isEmpty()) break
            for (row in page) {
                if (row.photoId == photoId) continue
                if (row.dim != sourceVec.size) continue
                val vector = VectorMath.decodeFloat16(row.vector)
                if (!VectorMath.isUsableImageEmbedding(vector)) continue
                allIds.add(row.photoId)
                allVectors.add(VectorMath.normalize(vector))
            }
            offset += page.size
            if (page.size < PagedIds.PAGE_SIZE) break
        }
        if (allIds.isEmpty()) return emptyList()
        val top = VectorMath.topK(
            query = sourceVec,
            ids = allIds.toLongArray(),
            vectors = allVectors.toTypedArray(),
            k = limit,
            minScore = minScore,
        )
        val best = top.firstOrNull { it.score.isFinite() }?.score ?: 0f
        val filtered = top.filter { it.score.isFinite() && it.score >= minScore && it.score >= best * relativeMin }
        android.util.Log.d(
            "SimilarSearch",
            "source=$photoId cached=${cachedVec != null} candidates=${allIds.size} " +
                "top=${top.take(6).map { it.id to it.score }} " +
                "kept=${filtered.size} minScore=$minScore",
        )
        val items = photos(filtered.map { it.id }).filter { it.backupOfPhotoId == null && !it.isVideo }
        val scoreById = filtered.associate { it.id to it.score }
        return items.mapNotNull { photo -> scoreById[photo.id]?.let { SimilarPhoto(photo, it) } }
    }

    private fun contentUri(photo: PhotoEntity): android.net.Uri =
        android.content.ContentUris.withAppendedId(
            android.provider.MediaStore.Files.getContentUri(
                android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY,
            ),
            photo.id,
        )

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

    fun observePendingEmbeddingCount(): Flow<Int> =
        embeddingDao.observePendingCount(
            OnnxEmbeddingEngine.MODEL_VERSION,
            EmbeddingRetry.MAX_ATTEMPTS,
        )

    /** Manual rebuild: drop rows and parked failures so every photo is retried. */
    suspend fun clearEmbeddingIndex() {
        embeddingDao.clearAll()
        embeddingDao.clearAllFailures()
    }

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

    companion object {
        const val DB_CHUNK = 900
        const val SEMANTIC_TOP_K = 60
        const val SEMANTIC_MIN_SCORE = 0.16f
        const val SIMILAR_MIN_SCORE = 0.78f
        const val SIMILAR_RELATIVE_MIN = 0.88f
        /** Grouped "Find similar" grid: explore down to the viewer slider floor. */
        const val SIMILAR_EXPLORE_FLOOR = 0.50f
        /** Cap per grouped result set; bands below the default can be expanded. */
        const val SIMILAR_EXPLORE_LIMIT = 200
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
