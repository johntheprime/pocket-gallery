package com.pocketgallery.data

import android.content.Context
import android.app.PendingIntent
import android.provider.MediaStore
import com.pocketgallery.data.db.AppDatabase
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.detection.ObjectDetectionPipeline
import com.pocketgallery.data.detection.ObjectEligibilitySummary
import com.pocketgallery.data.detection.YoloModelStore
import com.pocketgallery.data.embedding.EmbeddingEngine
import com.pocketgallery.data.embedding.EmbeddingRetry
import com.pocketgallery.data.embedding.OnnxEmbeddingEngine
import com.pocketgallery.data.embedding.HybridSimilarityScorer
import com.pocketgallery.data.embedding.RotationTolerantMatcher
import com.pocketgallery.data.embedding.ShapeDescriptor
import com.pocketgallery.data.embedding.TextureDescriptor
import com.pocketgallery.data.embedding.VectorMath
import com.pocketgallery.data.search.ObjectQueryMatcher
import com.pocketgallery.data.media.Blocklist
import com.pocketgallery.data.media.MediaStoreIndexer
import com.pocketgallery.data.media.MediaStoreRow
import com.pocketgallery.data.media.SyncResult
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.search.SearchQuery
import com.pocketgallery.data.search.SearchSections
import com.pocketgallery.data.settings.ResultLimit
import com.pocketgallery.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Single entry point for the UI layer (screens expose StateFlows through
 * ViewModels, docs/CONTEXT.md §5). Wraps Room DAOs, the MediaStore indexer
 * and settings; MediaStore writes (in-place compression, restore) land here.
 * Compression never deletes photos.
 */
class GalleryRepository(
    private val context: Context,
    private val db: AppDatabase,
    val settings: SettingsStore,
    private val embeddingEngine: EmbeddingEngine? = null,
) {
    private val photoDao = db.photoDao()
    private val searchDao = db.searchDao()
    private val embeddingDao = db.embeddingDao()
    private val objectDao = db.photoObjectDao()
    private val docWriter = SearchDocWriter(photoDao, searchDao)

    private val indexer by lazy {
        MediaStoreIndexer(context, photoDao, db.ocrLineDao(), searchDao, settings, embeddingDao)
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
            val result = block()
            // Let a running OCR pass know new photos arrived so it can put
            // them at the front of the queue immediately.
            if (result.inserted > 0) settings.bumpSyncGeneration()
            result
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
        objectDao.observeScansChanged(),
    ) { _, _, _, _ -> Unit }.drop(1)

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

    /**
     * Full-text search over OCR text, filenames and album names. Comma- or
     * semicolon-separated conditions are ANDed: a photo must match every
     * condition (possibly on different lines/fields). [limit] caps the
     * returned rows after backup copies are filtered out.
     */
    suspend fun search(
        query: String,
        limit: Int = ResultLimit.DEFAULT,
    ): List<PhotoEntity> {
        val conditionVariants = SearchQuery.matchVariants(query)
        if (conditionVariants.isEmpty()) return emptyList()
        var ids: Set<Long>? = null
        for (variants in conditionVariants) {
            if (variants.isEmpty()) continue
            // Alternatives inside one condition are OR'ed (e.g. glasses/glass);
            // conditions themselves are AND'ed.
            val next = HashSet<Long>()
            for (match in variants) next.addAll(searchDao.photoIdsMatching(match))
            val previous = ids
            val combined = if (previous == null) next else SearchSections.commonIds(listOf(previous, next))
            ids = combined
            if (combined.isEmpty()) return emptyList()
        }
        val hitIds = ids ?: return emptyList()
        val matched = photos(hitIds.toList())
            .filter { it.backupOfPhotoId == null }
            .sortedByDescending { it.dateTakenMs }
        return ResultLimit.apply(matched, limit)
    }

    /**
     * Three result groups kept distinct so the UI can show why each matched:
     * - [FusedSearchResults.exact]: OCR/filename/album FTS hits
     * - [FusedSearchResults.related]: semantic-only CLIP hits with cosine score
     * - [FusedSearchResults.objects]: YOLO-detected objects matching the query,
     *   with detector confidence (never mixed into the cosine scale)
     *
     * Each section falls back independently: no model/index just means that
     * section is empty, never that the other sections disappear.
     */
    suspend fun searchFused(query: String): FusedSearchResults {
        val limit = settings.resultLimit.first()
        val conditions = SearchQuery.conditions(query)
        val exact = search(query, limit)
        val exactIds = exact.mapTo(HashSet(exact.size)) { it.id }
        val semanticGroups = SearchQuery.semanticGroups(query)
        var related: List<SimilarPhoto> = emptyList()
        val engine = embeddingEngine
        if (semanticGroups.isNotEmpty() && engine != null && engine.isAvailable()) {
            val semantic = semanticPhotoIds(semanticGroups, engine, limit)
            if (!semantic.isNullOrEmpty()) {
                // Semantic hits are already score-descending; drop the photos
                // the text search found and any duplicate ids.
                val relatedIds = SearchSections.relatedIds(
                    exactIds = exactIds,
                    semanticIds = semantic.map { it.id },
                )
                // Room's IN query does not preserve order; rebuild in score order.
                val scoreById = semantic.associate { it.id to it.score }
                val byId = photos(relatedIds).associateBy { it.id }
                related = relatedIds.mapNotNull { id ->
                    val photo = byId[id]?.takeIf { it.backupOfPhotoId == null } ?: return@mapNotNull null
                    SimilarPhoto(photo, scoreById[id] ?: 0f)
                }
            }
        }
        val takenIds = exactIds + related.mapTo(HashSet(related.size)) { it.photo.id }
        val objects = objectMatches(conditions, takenIds, limit)
        return FusedSearchResults(exact = exact, related = related, objects = objects)
    }

    /**
     * Object-label hits for queries naming classes the installed detector
     * knows. With multiple conditions every condition must name a detector
     * class and the same photo must satisfy all of them.
     */
    private suspend fun objectMatches(
        conditions: List<String>,
        excludeIds: Set<Long>,
        limit: Int,
    ): List<SimilarPhoto> = withContext(Dispatchers.IO) {
        if (conditions.isEmpty()) return@withContext emptyList()
        val version = runCatching { YoloModelStore.activeInfo(context)?.version }.getOrNull()
            ?: return@withContext emptyList()
        val labels = objectDao.distinctLabels(version)
        if (labels.isEmpty()) return@withContext emptyList()
        val conditionLabels = conditions.map { condition ->
            buildList {
                addAll(ObjectQueryMatcher.matchingLabels(condition, labels))
                val semanticText = SearchQuery.semanticText(condition)
                if (semanticText != null && semanticText != condition) {
                    addAll(ObjectQueryMatcher.matchingLabels(semanticText, labels))
                }
            }.distinct()
        }
        if (conditionLabels.any { it.isEmpty() }) return@withContext emptyList()
        val effectiveLimit = ResultLimit.effective(limit)
        val perCondition = conditionLabels.map { matchedLabels ->
            val hits = objectDao.matchLabels(matchedLabels, version, effectiveLimit)
            // Keep each photo once at its best confidence for this condition.
            val best = HashMap<Long, Float>()
            for (hit in hits) {
                if (hit.photoId in excludeIds) continue
                val previous = best[hit.photoId]
                if (previous == null || hit.score > previous) best[hit.photoId] = hit.score
            }
            best
        }
        val ranked = SearchSections.combineConfidence(perCondition)
        if (ranked.isEmpty()) return@withContext emptyList()
        val scoreById = ranked.toMap()
        val orderedIds = ranked.map { it.first }
        val byId = photos(orderedIds).associateBy { it.id }
        ResultLimit.apply(
            orderedIds.mapNotNull { id ->
                val photo = byId[id]?.takeIf { it.backupOfPhotoId == null && !it.isVideo }
                    ?: return@mapNotNull null
                SimilarPhoto(photo, scoreById[id] ?: 0f)
            },
            limit,
        )
    }

    /**
     * Search result sets: lexical [exact] hits, semantic-only [related] hits
     * (CLIP cosine), and [objects] detected by YOLO (confidence). `all` is the
     * viewer order.
     */
    data class FusedSearchResults(
        val exact: List<PhotoEntity> = emptyList(),
        val related: List<SimilarPhoto> = emptyList(),
        val objects: List<SimilarPhoto> = emptyList(),
    ) {
        val all: List<PhotoEntity>
            get() = exact + related.map { it.photo } + objects.map { it.photo }
        val isEmpty: Boolean
            get() = exact.isEmpty() && related.isEmpty() && objects.isEmpty()
    }

    private suspend fun semanticPhotoIds(
        queryGroups: List<List<String>>,
        engine: EmbeddingEngine,
        limit: Int,
    ): List<VectorMath.ScoredId>? =
        withContext(Dispatchers.IO) {
            if (queryGroups.isEmpty()) return@withContext emptyList()
            // Each condition group holds its base phrase plus synonym variants;
            // the photo keeps the best cosine inside the group (OR).
            val vectorGroups = ArrayList<List<FloatArray>>(queryGroups.size)
            for (group in queryGroups) {
                val vectors = ArrayList<FloatArray>(group.size)
                for (query in group) {
                    val text = runCatching { engine.embedText(query) }.getOrNull()
                        ?: return@withContext null
                    vectors.add(VectorMath.normalize(text.vector))
                }
                if (vectors.isEmpty()) return@withContext emptyList()
                vectorGroups.add(vectors)
            }
            val dim = vectorGroups.first().first().size
            if (vectorGroups.any { group -> group.any { it.size != dim } }) return@withContext null
            // Stream active gallery CLIP vectors via keyset pagination with a
            // zero-allocation scratch buffer so large libraries avoid per-row
            // FloatArray churn and malformed rows never crash semantic search.
            val k = ResultLimit.effective(limit)
            val collector = VectorMath.TopKCollector(k)
            val scratch = FloatArray(dim)
            var afterId = Long.MIN_VALUE
            while (true) {
                val page = embeddingDao.pageActiveByModelAfter(
                    modelVersion = engine.modelVersion,
                    afterPhotoId = afterId,
                    limit = PagedIds.PAGE_SIZE,
                )
                if (page.isEmpty()) break
                for (row in page) {
                    if (row.dim != dim) continue
                    if (!VectorMath.decodeNormalizedInto(row.vector, scratch, requireUsable = true)) continue
                    var sum = 0f
                    var matchesAll = true
                    for (group in vectorGroups) {
                        var groupBest = Float.NEGATIVE_INFINITY
                        for (q in group) {
                            val sc = VectorMath.dot(q, scratch)
                            if (sc.isFinite() && sc > groupBest) groupBest = sc
                        }
                        if (!groupBest.isFinite() || groupBest < SEMANTIC_MIN_SCORE) {
                            matchesAll = false
                            break
                        }
                        sum += groupBest
                    }
                    if (matchesAll) collector.offer(row.photoId, sum / vectorGroups.size)
                }
                afterId = page.last().photoId
                if (page.size < PagedIds.PAGE_SIZE) break
            }
            collector.toSortedList()
        }

    data class SimilarPhoto(val photo: PhotoEntity, val score: Float)

    /**
     * Find photos visually similar to [photoId] via two-stage offline search:
     * 1) Keyset-stream active gallery CLIP vectors into a bounded top-K heap
     *    (backup/video excluded in SQL; malformed rows safely skipped).
     * 2) Fetch canonical shape sidecar descriptors (`photo_shape_features`) ONLY
     *    for the top-K pool and apply foreground-aware gated hybrid reranking
     *    ([HybridSimilarityScorer]) with query-side in-plane rotation tolerance
     *    ([RotationTolerantMatcher]). Falls back cleanly to CLIP-only when shape
     *    sidecar rows are absent.
     */
    suspend fun similarPhotos(
        photoId: Long,
        limit: Int = 20,
        minScore: Float = SIMILAR_MIN_SCORE,
        relativeMin: Float = SIMILAR_RELATIVE_MIN,
        shapePriority: Boolean = false,
    ): List<SimilarPhoto> = withContext(Dispatchers.IO) {
        val engine = embeddingEngine ?: return@withContext emptyList()
        if (!engine.isAvailable()) return@withContext emptyList()
        val sourcePhoto = photoDao.byId(photoId)
        val cachedEmbRow = embeddingDao.byPhoto(photoId)
            ?.takeIf { row ->
                row.modelVersion == engine.modelVersion &&
                    row.dim == engine.dim &&
                    (sourcePhoto == null ||
                        ((row.sourceModifiedMs > 0L || row.sourceSizeBytes > 0L) &&
                            row.sourceModifiedMs == sourcePhoto.dateModifiedMs &&
                            row.sourceSizeBytes == sourcePhoto.sizeBytes))
            }
        val cachedVec = cachedEmbRow?.let { row ->
            VectorMath.decodeFloat16OrNull(row.vector, row.dim)
                ?.takeIf { VectorMath.isUsableImageEmbedding(it) }
        }
        val activeShapeVer = engine.shapeFeatureVersion
        val cachedShapeRow = if (activeShapeVer != null) {
            embeddingDao.shapeByPhoto(photoId, activeShapeVer)
                ?.takeIf { row ->
                    sourcePhoto == null ||
                        ((row.sourceModifiedMs > 0L || row.sourceSizeBytes > 0L) &&
                            row.sourceModifiedMs == sourcePhoto.dateModifiedMs &&
                            row.sourceSizeBytes == sourcePhoto.sizeBytes)
                }
        } else {
            null
        }
        val cachedShapeVec = cachedShapeRow?.let { row ->
            VectorMath.decodeFloat16OrNull(row.vector, row.dim)
                ?.takeIf { row.dim == ShapeDescriptor.DIM && VectorMath.l2Norm(it) > 1e-6f }
        }
        val cachedTextureVec = cachedShapeRow?.let { row ->
            row.textureVector?.let { tex ->
                VectorMath.decodeFloat16OrNull(tex, row.textureDim)
                    ?.takeIf { row.textureDim == TextureDescriptor.DIM && VectorMath.l2Norm(it) > 1e-6f }
            }
        }
        val cachedRoiVec = cachedShapeRow?.let { row ->
            row.roiVector?.let { roi ->
                VectorMath.decodeFloat16OrNull(roi, row.roiDim)
                    ?.takeIf { VectorMath.l2Norm(it) > 1e-6f }
            }
        }

        val sourceVec: FloatArray
        var sourceShapeVec: FloatArray? = cachedShapeVec?.let { VectorMath.normalize(it) }
        var sourceTextureVec: FloatArray? = cachedTextureVec
        var sourceRoiVec: FloatArray? = cachedRoiVec
        var sourceFg: Float = cachedShapeRow?.foregroundConfidence ?: 0f

        if (cachedVec != null && sourceShapeVec != null) {
            sourceVec = VectorMath.normalize(cachedVec)
        } else {
            val photo = sourcePhoto ?: return@withContext emptyList()
            val output = runCatching {
                engine.embedImageWithShape(context, contentUri(photo))
            }.getOrNull()
            if (output != null) {
                sourceVec = VectorMath.normalize(output.embedding.vector)
                val nowMs = System.currentTimeMillis()
                val shapeEntity = output.shape?.let { sh ->
                    sourceShapeVec = VectorMath.normalize(sh.vector)
                    sourceTextureVec = sh.textureVector
                        ?.takeIf { it.all { v -> v.isFinite() } && VectorMath.l2Norm(it) > 1e-6f }
                    sourceRoiVec = output.roiEmbedding?.vector
                        ?.takeIf { it.all { v -> v.isFinite() } && VectorMath.l2Norm(it) > 1e-6f }
                    sourceFg = sh.foregroundConfidence
                    com.pocketgallery.data.db.entity.PhotoShapeFeatureEntity(
                        photoId = photoId,
                        vector = VectorMath.encodeFloat16(sh.vector),
                        dim = sh.vector.size,
                        featureVersion = TextureDescriptor.INDEX_VERSION,
                        foregroundConfidence = sh.foregroundConfidence,
                        textureVector = sh.textureVector?.let { VectorMath.encodeFloat16(it) },
                        textureDim = sh.textureVector?.size ?: 0,
                        roiVector = output.roiEmbedding?.let { VectorMath.encodeFloat16(it.vector) },
                        roiDim = output.roiEmbedding?.dim ?: 0,
                        sourceModifiedMs = photo.dateModifiedMs,
                        sourceSizeBytes = photo.sizeBytes,
                        indexedAtMs = nowMs,
                    )
                }
                if (output.embedding.modelGeneration == engine.currentGeneration &&
                    output.embedding.modelVersion == engine.modelVersion
                ) {
                    runCatching {
                        embeddingDao.saveEmbeddingAndShape(
                            row = com.pocketgallery.data.db.entity.PhotoEmbeddingEntity(
                                photoId = photoId,
                                vector = VectorMath.encodeFloat16(sourceVec),
                                dim = output.embedding.dim,
                                modelVersion = output.embedding.modelVersion,
                                indexedAtMs = nowMs,
                                sourceModifiedMs = photo.dateModifiedMs,
                                sourceSizeBytes = photo.sizeBytes,
                            ),
                            shape = shapeEntity,
                        )
                        if (output.embedding.modelGeneration != engine.currentGeneration ||
                            output.embedding.modelVersion != engine.modelVersion
                        ) {
                            embeddingDao.deleteByPhotos(listOf(photoId))
                        }
                    }
                }
            } else if (cachedVec != null) {
                sourceVec = VectorMath.normalize(cachedVec)
            } else {
                return@withContext emptyList()
            }
        }

        return@withContext rankSimilar(
            sourceVec = sourceVec,
            sourceShapeVec = sourceShapeVec,
            sourceTextureVec = sourceTextureVec,
            sourceRoiVec = sourceRoiVec,
            sourceFg = sourceFg,
            activeShapeVer = activeShapeVer,
            excludePhotoId = photoId,
            limit = limit,
            minScore = minScore,
            relativeMin = relativeMin,
            shapePriority = shapePriority,
        )
    }

    data class RegionSimilarResult(
        val rows: List<SimilarPhoto>,
        /** EXIF-upright dimensions of the source photo, for overlay mapping. */
        val displayedWidth: Int,
        val displayedHeight: Int,
    )

    /**
     * Find photos visually similar to one rectangular region of [photoId].
     * The user's normalized [region] is cropped from the EXIF-upright image,
     * embedded with the same MobileCLIP + shape recipe as the gallery index,
     * and ranked against all indexed full-photo vectors with the two-stage
     * hybrid scorer. No new models, schema, or per-photo crop index needed.
     */
    suspend fun similarPhotosForRegion(
        photoId: Long,
        region: com.pocketgallery.data.embedding.RegionCrop.NormRect,
        limit: Int = 20,
        minScore: Float = SIMILAR_EXPLORE_FLOOR,
        relativeMin: Float = 0f,
        shapePriority: Boolean = false,
    ): RegionSimilarResult = withContext(Dispatchers.IO) {
        val engine = embeddingEngine ?: return@withContext RegionSimilarResult(emptyList(), 0, 0)
        if (!engine.isAvailable() || !region.valid) {
            return@withContext RegionSimilarResult(emptyList(), 0, 0)
        }
        val photo = photoDao.byId(photoId)
            ?: return@withContext RegionSimilarResult(emptyList(), 0, 0)
        val output = runCatching {
            engine.embedImageRegion(context, contentUri(photo), region)
        }.getOrNull() ?: return@withContext RegionSimilarResult(emptyList(), 0, 0)
        val rows = rankSimilar(
            sourceVec = VectorMath.normalize(output.embedding.vector),
            sourceShapeVec = output.shape?.let { VectorMath.normalize(it.vector) },
            sourceTextureVec = output.shape?.textureVector,
            sourceRoiVec = output.roiEmbedding?.vector,
            sourceFg = output.shape?.foregroundConfidence ?: 0f,
            activeShapeVer = engine.shapeFeatureVersion,
            excludePhotoId = photoId,
            limit = limit,
            minScore = minScore,
            relativeMin = relativeMin,
            shapePriority = shapePriority,
        )
        android.util.Log.d(
            "SimilarSearch",
            "region source=$photoId rect=$region kept=${rows.size} minScore=$minScore",
        )
        RegionSimilarResult(rows, output.uprightWidth, output.uprightHeight)
    }

    /** Shared two-stage CLIP + gated-shape ranking for full-photo and region queries. */
    private suspend fun rankSimilar(
        sourceVec: FloatArray,
        sourceShapeVec: FloatArray?,
        sourceTextureVec: FloatArray?,
        sourceRoiVec: FloatArray?,
        sourceFg: Float,
        activeShapeVer: String?,
        excludePhotoId: Long,
        limit: Int,
        minScore: Float,
        relativeMin: Float,
        shapePriority: Boolean = false,
    ): List<SimilarPhoto> {
        val engine = embeddingEngine ?: return emptyList()
        val poolK = HybridSimilarityScorer.rerankPoolSize(limit)
        // Collect down to slightly below minScore (clipped at explore floor) so
        // strong shape matches sitting just under minScore can be promoted cleanly.
        val stage1Floor = minOf(minScore, SIMILAR_EXPLORE_FLOOR)
        val boundedCollector = if (poolK == Int.MAX_VALUE) null else VectorMath.TopKCollector(poolK)
        val allCandidates = if (poolK == Int.MAX_VALUE) ArrayList<VectorMath.ScoredId>(512) else null
        val clipScratch = FloatArray(sourceVec.size)
        var scanned = 0
        var afterId = Long.MIN_VALUE
        while (true) {
            val page = embeddingDao.pageActiveByModelAfter(
                modelVersion = engine.modelVersion,
                afterPhotoId = afterId,
                limit = PagedIds.PAGE_SIZE,
            )
            if (page.isEmpty()) break
            for (row in page) {
                if (row.photoId == excludePhotoId) continue
                if (row.dim != sourceVec.size) continue
                if (!VectorMath.decodeNormalizedInto(row.vector, clipScratch, requireUsable = true)) continue
                scanned++
                val score = VectorMath.dot(sourceVec, clipScratch)
                if (score.isFinite() && score >= stage1Floor) {
                    if (boundedCollector != null) {
                        boundedCollector.offer(row.photoId, score)
                    } else {
                        allCandidates!!.add(VectorMath.ScoredId(row.photoId, score))
                    }
                }
            }
            afterId = page.last().photoId
            if (page.size < PagedIds.PAGE_SIZE) break
        }
        val stage1 = boundedCollector?.toSortedList() ?: allCandidates!!.also {
            it.sortWith(compareByDescending<VectorMath.ScoredId> { s -> s.score }.thenBy { s -> s.id })
        }
        if (stage1.isEmpty()) return emptyList()

        // Stage 2: chunked streaming shape rerank (bounds peak shape memory to
        // DB_CHUNK rows even for ResultLimit.ALL and avoids per-row FloatArray allocs).
        val srcShape = sourceShapeVec
        // In ignore-color mode the stored shape descriptors drive the ranking
        // regardless of the foreground gate; otherwise the calibrated gate
        // keeps CLIP scores untouched for scenes without localized objects.
        val useShape = srcShape != null && activeShapeVer != null &&
            (shapePriority || sourceFg > HybridSimilarityScorer.FOREGROUND_FLOOR)
        val shapeScratch = if (useShape) FloatArray(ShapeDescriptor.DIM) else null
        // Precompute rotated query descriptors once per search so in-plane
        // rotated candidates match on the same canonical sidecars (no rebuild).
        val shapeVariants = if (useShape && srcShape != null) {
            RotationTolerantMatcher.hogVariants(srcShape)
        } else {
            null
        }
        // Texture rerank shares the shape gates; ignore-color mode deliberately
        // keeps the tone-agnostic contract by never passing a texture score.
        val srcTexture = if (useShape && !shapePriority) sourceTextureVec else null
        val textureVariants = srcTexture?.let { RotationTolerantMatcher.textureVariants(it) }
        val textureScratch = if (srcTexture != null) FloatArray(TextureDescriptor.DIM) else null
        // ROI CLIP rerank shares the shape gates too; dim-mismatched legacy
        // rows (or a custom-model swap mid-index) fall back to null cleanly.
        val srcRoi = if (useShape && !shapePriority) sourceRoiVec else null
        val roiScratch = srcRoi?.let { FloatArray(it.size) }
        val finalBounded = if (limit == Int.MAX_VALUE) null else VectorMath.TopKCollector(limit)
        val finalAll = if (limit == Int.MAX_VALUE) ArrayList<VectorMath.ScoredId>(stage1.size.coerceAtMost(2048)) else null
        var shapeRowsLoaded = 0

        for (chunk in stage1.chunked(DB_CHUNK)) {
            val chunkShapes = if (useShape) {
                embeddingDao.shapesByPhotoIds(chunk.map { it.id }, activeShapeVer!!)
                    .also { shapeRowsLoaded += it.size }
                    .associateBy { it.photoId }
            } else {
                emptyMap()
            }
            for (cand in chunk) {
                val shapeRow = chunkShapes[cand.id]
                val hasCandidateShape = shapeVariants != null &&
                    shapeRow != null &&
                    shapeRow.dim == ShapeDescriptor.DIM &&
                    VectorMath.decodeNormalizedInto(shapeRow.vector, shapeScratch!!, requireUsable = false)
                val candidateTexture = if (
                    hasCandidateShape &&
                    srcTexture != null &&
                    shapeRow!!.textureDim == TextureDescriptor.DIM &&
                    shapeRow.textureVector != null &&
                    VectorMath.decodeNormalizedInto(
                        shapeRow.textureVector,
                        textureScratch!!,
                        requireUsable = false,
                    )
                ) {
                    textureScratch
                } else {
                    null
                }
                val rotationMatch = if (hasCandidateShape) {
                    RotationTolerantMatcher.bestPair(
                        shapeVariants = shapeVariants!!,
                        textureVariants = textureVariants,
                        candidateShape = shapeScratch!!,
                        candidateTexture = candidateTexture,
                    )
                } else {
                    null
                }
                val shapeScore = rotationMatch?.shapeScore
                val textureScore = rotationMatch?.textureScore
                // ROI CLIP sees the stored upright crop; only blend it when the
                // best shape alignment is upright, so a rotated match is not
                // penalised by a misaligned semantic crop vector.
                val roiScore = if (
                    srcRoi != null &&
                    (rotationMatch == null || rotationMatch.angleDeg == 0f) &&
                    shapeRow != null &&
                    shapeRow.roiDim == srcRoi.size &&
                    shapeRow.roiVector != null &&
                    VectorMath.decodeNormalizedInto(shapeRow.roiVector, roiScratch!!, requireUsable = true)
                ) {
                    VectorMath.dot(srcRoi, roiScratch)
                } else {
                    null
                }
                val finalScore = if (shapePriority && shapeScore != null) {
                    HybridSimilarityScorer.scoreShapePriority(
                        clipScore = cand.score,
                        shapeScore = shapeScore,
                    )
                } else {
                    HybridSimilarityScorer.score(
                        clipScore = cand.score,
                        shapeScore = shapeScore,
                        sourceForeground = sourceFg,
                        candidateForeground = shapeRow?.foregroundConfidence ?: 0f,
                        textureScore = textureScore,
                        roiClipScore = roiScore,
                    )
                }
                if (finalScore.isFinite() && finalScore >= minScore) {
                    if (finalBounded != null) {
                        finalBounded.offer(cand.id, finalScore)
                    } else {
                        finalAll!!.add(VectorMath.ScoredId(cand.id, finalScore))
                    }
                }
            }
        }

        val reranked = finalBounded?.toSortedList() ?: finalAll!!.also {
            it.sortWith(compareByDescending<VectorMath.ScoredId> { s -> s.score }.thenBy { s -> s.id })
        }

        val best = reranked.firstOrNull { it.score.isFinite() }?.score ?: 0f
        val filtered = reranked.filter {
            it.score.isFinite() && it.score >= minScore && it.score >= best * relativeMin
        }
        android.util.Log.d(
            "SimilarSearch",
            "source=$excludePhotoId shape=${srcShape != null} fg=${"%.2f".format(sourceFg)} " +
                "scanned=$scanned pool=${stage1.size} shapeRows=$shapeRowsLoaded " +
                "top=${reranked.take(6).map { it.id to it.score }} " +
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

    /** Count/bytes of backup original copies, for the Compress hub and Settings. */
    fun observeOriginalsSummary(): Flow<com.pocketgallery.data.compress.OriginalsSummary> =
        observeOriginalBackups().map { list ->
            com.pocketgallery.data.compress.OriginalsSummary(
                count = list.size,
                bytes = list.sumOf { it.sizeBytes },
            )
        }

    /** Ordered non-backup gallery ids only, for cheap neighbor linking. */
    suspend fun galleryIds(): List<Long> = photoDao.galleryIds()

    /** Original copies of compressed photos, shown only in the originals album. */
    fun observeOriginalBackups(): Flow<List<PhotoEntity>> =
        photoDao.observeBackupIds()
            .distinctUntilChanged()
            .map { photos(it) }

    /** OCR queue size, used by the automatic-scan trigger and the top bar. */
    suspend fun pendingOcrCount(): Int = photoDao.pendingOcrCount()

    fun observePendingOcrCount(): Flow<Int> = photoDao.observePendingOcrCount()

    /** Total indexed photo count, used for the high-volume OCR advice. */
    fun observeTotalPhotoCount(): Flow<Int> = photoDao.observeTotalCount()

    /** Mark all gallery images pending so the next OCR scan overwrites old text. */
    suspend fun resetOcrForRescan(): Int = photoDao.resetOcrStatusForAll()

    /** Requeue previously failed OCR rows so a user-started scan retries them. */
    suspend fun requeueFailedOcr(): Int = photoDao.requeueFailedOcr()

    fun observePendingEmbeddingCount(): Flow<Int> = flow {
        // Resolve the active model off the main thread when the flow starts,
        // instead of doing asset/package file checks during ViewModel creation.
        val (version, shapeVersion) = withContext(Dispatchers.IO) {
            val eng = embeddingEngine
            (eng?.modelVersion ?: OnnxEmbeddingEngine.MODEL_VERSION) to eng?.shapeFeatureVersion
        }
        emitAll(
            embeddingDao.observePendingCount(
                version,
                EmbeddingRetry.MAX_ATTEMPTS,
                shapeVersion,
            ),
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observePendingObjectCount(detectorVersion: String): Flow<Int> =
        settings.objectHeavyTextLines.flatMapLatest { heavyLines ->
            objectDao.observePendingCount(
                detectorVersion,
                ObjectDetectionPipeline.MAX_ATTEMPTS,
                heavyLines,
            )
        }

    /** Live OCR-eligibility counts for automatic object detection. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeObjectEligibility(): Flow<ObjectEligibilitySummary> =
        settings.objectHeavyTextLines.flatMapLatest { heavyLines ->
            combine(
                objectDao.observeNeedsOcrCount(),
                objectDao.observeEligibleCount(heavyLines),
                objectDao.observeHeavyTextCount(heavyLines),
            ) { needsOcr, eligible, heavyText ->
                ObjectEligibilitySummary(needsOcr, eligible, heavyText)
            }
        }

    suspend fun objectEligibility(): ObjectEligibilitySummary = withContext(Dispatchers.IO) {
        val heavyLines = settings.objectHeavyTextLines.first()
        ObjectEligibilitySummary(
            needsOcr = objectDao.needsOcrCount(),
            eligible = objectDao.eligibleCount(heavyLines),
            heavyText = objectDao.heavyTextCount(heavyLines),
        )
    }

    /** Manual rebuild: drop rows and parked failures so every photo is retried. */
    suspend fun clearEmbeddingIndex() {
        embeddingDao.clearIndexAtomically()
    }

    companion object {
        const val DB_CHUNK = 900
        const val SEMANTIC_MIN_SCORE = 0.16f
        const val SIMILAR_MIN_SCORE = 0.78f
        const val SIMILAR_RELATIVE_MIN = 0.88f
        /** Grouped "Find similar" grid: explore down to the viewer slider floor. */
        const val SIMILAR_EXPLORE_FLOOR = 0.50f
    }

    /**
     * One system write consent for [ids] (keep the list within
     * [com.pocketgallery.data.media.WriteRequests.MAX_URIS_PER_REQUEST]).
     * Never create several requests ahead of time: MediaProvider creates them
     * with a fixed requestCode and FLAG_CANCEL_CURRENT, so a later request
     * cancels any earlier unsent PendingIntent. Callers must request the next
     * chunk only after the previous chunk's consent result returns.
     */
    suspend fun prepareWrite(ids: List<Long>): PendingIntent = withContext(Dispatchers.IO) {
        MediaStore.createWriteRequest(context.contentResolver, mediaUris(ids))
    }

    /** Single-item write consent. */
    suspend fun prepareWrite(id: Long): PendingIntent = prepareWrite(listOf(id))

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
