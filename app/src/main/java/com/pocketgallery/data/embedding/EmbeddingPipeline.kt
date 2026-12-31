package com.pocketgallery.data.embedding

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.dao.EmbeddingDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.entity.EmbeddingFailureEntity
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import com.pocketgallery.data.db.entity.PhotoShapeFeatureEntity
import com.pocketgallery.data.ocr.ParallelBatch
import com.pocketgallery.data.settings.SettingsStore
import com.pocketgallery.data.thermal.DeviceThermal
import com.pocketgallery.data.thermal.ThermalGovernor
import com.pocketgallery.data.thermal.ThermalPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class EmbedSummary(
    val processed: Int,
    val embedded: Int,
    val failed: Int,
    val skipped: Int = 0,
)

/**
 * Offline embedding indexer (CLIP). Indexes photos missing a current-model
 * embedding. Resumable by construction (rows are upserted per photo).
 */
class EmbeddingPipeline(
    private val context: Context,
    private val engine: EmbeddingEngine,
    private val photoDao: PhotoDao,
    private val embeddingDao: EmbeddingDao,
    private val settings: SettingsStore,
    /** Creates one isolated engine session per batch worker. */
    private val engineFactory: () -> EmbeddingEngine = { engine },
    private val thermal: ThermalGovernor =
        DeviceThermal.governor(context).withPolicy(ThermalPolicy::batchBudget),
) {
    /** Resolved per call so a model imported/reset in Settings takes effect. */
    val modelVersion: String get() = engine.modelVersion

    /** Model version + recipe fingerprint the rows are built under. */
    val indexFingerprint: String
        get() = EmbeddingFingerprint.indexLabel(engine.modelVersion, engine.fingerprint)

    suspend fun pendingCount(): Int =
        embeddingDao.pendingCount(modelVersion, EmbeddingRetry.MAX_ATTEMPTS, engine.shapeFeatureVersion)

    fun isAvailable(): Boolean = engine.isAvailable()

    /**
     * Drops the stored index when the model files or the preprocessing/codec
     * recipe changed since it was built, so a fix cannot silently leave rows
     * that still look valid but rank badly. Returns true when rows were
     * cleared (a full rebuild is needed); a missing stored label adopts the
     * current recipe without touching a healthy index.
     */
    suspend fun ensureIndexFingerprint(): Boolean {
        if (engine.fingerprint.isBlank()) return false
        val current = indexFingerprint
        val stored = runCatching { settings.embeddingIndexFingerprintOnce() }.getOrNull()
        val existingRows = runCatching { embeddingDao.totalEmbeddingCount() }.getOrDefault(0)
        if (!EmbeddingFingerprint.invalidatesIndex(stored, current, existingRows)) {
            if (stored == null) runCatching { settings.setEmbeddingIndexFingerprint(current) }
            return false
        }
        val cleared = runCatching {
            embeddingDao.clearIndexAtomically()
        }.isSuccess
        android.util.Log.d(
            TAG,
            "embedding recipe changed ($stored -> $current, existingRows=$existingRows), cleared=$cleared",
        )
        if (cleared) {
            runCatching { settings.setEmbeddingIndexFingerprint(current) }
        }
        return cleared
    }

    suspend fun scanAll(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): EmbedSummary {
        if (!isAvailable()) return EmbedSummary(0, 0, 0)
        val startedNs = System.nanoTime()
        ensureIndexFingerprint()
        runCatching { embeddingDao.deleteStaleRowsAtomically() }
        // Rows written by an earlier build can hold degenerate vectors that the
        // pending query would never repair; sweep them once. New rows are
        // validated before every write, so repeating the sweep on each scan
        // only re-reads the whole index (about 1 s with 8k+ rows).
        val purgeDone = runCatching { settings.embeddingPurgeVersionOnce() }.getOrDefault(0)
        if (purgeDone < PURGE_VERSION) {
            val purge = runCatching { purgeDegenerateRows() }
            val purged = purge.getOrDefault(0)
            if (purged > 0) {
                android.util.Log.d(TAG, "purged $purged degenerate embeddings")
            }
            if (purge.isSuccess) {
                runCatching { settings.setEmbeddingPurgeVersion(PURGE_VERSION) }
            }
        }
        val parked = runCatching { embeddingDao.failureCount() }.getOrDefault(0)
        if (parked > 0) android.util.Log.d(TAG, "parked embedding failures=$parked")
        val pendingIds = loadPendingIds()
        if (pendingIds.isEmpty()) return EmbedSummary(0, 0, 0)
        val workers = workerCount()
        android.util.Log.d(
            TAG,
            "scan start pending=${pendingIds.size} workers=$workers " +
                "setupMs=${(System.nanoTime() - startedNs) / 1_000_000}",
        )

        val opened = ArrayList<EmbeddingEngine>(workers + 1)
        fun openSession(): EmbeddingEngine {
            val session = runCatching { engineFactory() }.getOrNull()
                ?: runCatching { engine.newSession() }.getOrNull()
                ?: engine
            if (session !== engine) opened.add(session)
            return session
        }
        val first = openSession()
        val sessions: List<EmbeddingEngine> = when {
            workers == 1 -> listOf(first)
            // ONNX Runtime sessions accept concurrent Run calls and share one
            // copy of the model weights; separate sessions duplicated the model
            // and thrashed the caches.
            first.supportsConcurrentRuns && first !== engine -> List(workers) { first }
            else -> {
                if (first !== engine) {
                    opened.remove(first)
                    runCatching { first.close() }
                }
                List(workers) { openSession() }
            }
        }
        val embedded = AtomicInteger(0)
        val failed = AtomicInteger(0)
        try {
            val done = ParallelBatch.forEach(
                items = pendingIds,
                workers = workers,
                isCancelled = isCancelled,
                onProgress = onProgress,
                thermal = thermal,
                parkSurplus = true,
            ) { worker, photoId ->
                val ok = try {
                    embedPhoto(photoId, sessions[worker])
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w(TAG, "embed failed photoId=$photoId: ${e.message}", e)
                    recordFailure(photoId, e)
                    false
                }
                if (ok) embedded.incrementAndGet() else failed.incrementAndGet()
            }
            android.util.Log.d(
                TAG,
                "scan finished workers=$workers processed=$done embedded=${embedded.get()} " +
                    "failed=${failed.get()} elapsedMs=${(System.nanoTime() - startedNs) / 1_000_000}",
            )
            return EmbedSummary(done, embedded.get(), failed.get())
        } finally {
            opened.distinctBy { System.identityHashCode(it) }
                .forEach { session -> runCatching { session.close() } }
        }
    }

    suspend fun embedPhoto(photoId: Long): Boolean = embedPhoto(photoId, engine)

    /** Loads the pending queue newest-first with keyset pagination. */
    private suspend fun loadPendingIds(): List<Long> {
        val ids = ArrayList<Long>()
        var beforeId = Long.MAX_VALUE
        while (true) {
            val page = embeddingDao.pendingPhotoIdsBefore(
                modelVersion = modelVersion,
                maxAttempts = EmbeddingRetry.MAX_ATTEMPTS,
                limit = PagedIds.PAGE_SIZE,
                beforeId = beforeId,
                shapeVersion = engine.shapeFeatureVersion,
            )
            ids.addAll(page)
            if (page.size < PagedIds.PAGE_SIZE) break
            beforeId = page.last()
        }
        return ids
    }

    /**
     * Removes stored embeddings that fail [VectorMath.isUsableImageEmbedding].
     * Paged so the read stays under the CursorWindow limit.
     */
    private suspend fun purgeDegenerateRows(): Int {
        val bad = ArrayList<Long>()
        var offset = 0
        while (true) {
            val page = embeddingDao.page(EMBEDDING_PURGE_PAGE, offset)
            if (page.isEmpty()) break
            for (row in page) {
                val vector = VectorMath.decodeFloat16OrNull(row.vector, row.dim)
                if (vector == null || !VectorMath.isUsableImageEmbedding(vector)) bad.add(row.photoId)
            }
            offset += page.size
            if (page.size < EMBEDDING_PURGE_PAGE) break
        }
        for (id in bad) runCatching { embeddingDao.deleteByPhotos(listOf(id)) }
        return bad.size
    }

    private suspend fun embedPhoto(photoId: Long, session: EmbeddingEngine): Boolean =
        withContext(Dispatchers.IO) {
            val photo = photoDao.byId(photoId) ?: return@withContext false
            if (photo.isVideo || photo.backupOfPhotoId != null) return@withContext false
            val output = session.embedImageWithShape(context, uri(photo.id))
            val result = output.embedding
            // Drop stale results produced by a model generation replaced mid-run.
            if (result.modelGeneration != engine.currentGeneration || result.modelVersion != engine.modelVersion) {
                return@withContext false
            }
            if (!VectorMath.isUsableImageEmbedding(result.vector)) {
                // Thrown (not returned) so scanAll records a persisted failure.
                throw IllegalArgumentException("degenerate image embedding")
            }
            val nowMs = System.currentTimeMillis()
            val shapeEntity = output.shape?.let { shape ->
                PhotoShapeFeatureEntity(
                    photoId = photoId,
                    vector = VectorMath.encodeFloat16(shape.vector),
                    dim = shape.vector.size,
                    // Row version covers HOG + ROI color/texture + ROI CLIP;
                    // a change flags the row pending via featureVersion
                    // mismatch.
                    featureVersion = TextureDescriptor.INDEX_VERSION,
                    foregroundConfidence = shape.foregroundConfidence,
                    textureVector = shape.textureVector?.let { VectorMath.encodeFloat16(it) },
                    textureDim = shape.textureVector?.size ?: 0,
                    roiVector = output.roiEmbedding?.let { VectorMath.encodeFloat16(it.vector) },
                    roiDim = output.roiEmbedding?.dim ?: 0,
                    sourceModifiedMs = photo.dateModifiedMs,
                    sourceSizeBytes = photo.sizeBytes,
                    indexedAtMs = nowMs,
                )
            }
            // One transaction stores CLIP + shape sidecar and clears any parked failure.
            embeddingDao.saveEmbeddingAndShape(
                row = PhotoEmbeddingEntity(
                    photoId = photoId,
                    vector = VectorMath.encodeFloat16(result.vector),
                    dim = result.dim,
                    modelVersion = result.modelVersion,
                    indexedAtMs = nowMs,
                    sourceModifiedMs = photo.dateModifiedMs,
                    sourceSizeBytes = photo.sizeBytes,
                ),
                shape = shapeEntity,
            )
            // Post-write generation re-check guarantees linearizability if a swap raced during Room IO.
            if (result.modelGeneration != engine.currentGeneration || result.modelVersion != engine.modelVersion) {
                runCatching { embeddingDao.deleteByPhotos(listOf(photoId)) }
                return@withContext false
            }
            true
        }

    /** Persists the attempt so the photo is parked after repeated failures. */
    private suspend fun recordFailure(photoId: Long, error: Exception) {
        runCatching {
            val attempts = (embeddingDao.failure(photoId)?.attempts ?: 0) + 1
            embeddingDao.upsertFailure(
                EmbeddingFailureEntity(
                    photoId = photoId,
                    message = error.message ?: error.javaClass.simpleName,
                    attempts = attempts,
                    lastAttemptMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun uri(photoId: Long): Uri =
        android.content.ContentUris.withAppendedId(
            android.provider.MediaStore.Files.getContentUri(
                android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY,
            ),
            photoId,
        )

    /**
     * Shared-session pool sized from cores and RAM; the thermal governor trims
     * concurrency under heat (see [ThermalPolicy.batchBudget]).
     */
    private fun workerCount(): Int {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val lowRam = manager?.isLowRamDevice == true
        val totalRamMb = if (manager != null) {
            val info = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(info)
            info.totalMem / (1024L * 1024L)
        } else {
            0L
        }
        return EmbeddingConcurrency.scanWorkers(
            cores = Runtime.getRuntime().availableProcessors(),
            lowRam = lowRam,
            totalRamMb = totalRamMb,
        )
    }

    private companion object {
        const val TAG = "EmbeddingPipeline"
        const val EMBEDDING_PURGE_PAGE = 500
        const val PURGE_VERSION = 1
    }
}
