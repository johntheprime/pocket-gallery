package com.pocketgallery.data.embedding

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.dao.EmbeddingDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.entity.EmbeddingFailureEntity
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import com.pocketgallery.data.ocr.ParallelBatch
import com.pocketgallery.data.settings.SettingsStore
import com.pocketgallery.data.thermal.DeviceThermal
import com.pocketgallery.data.thermal.ThermalGovernor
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
    private val thermal: ThermalGovernor = DeviceThermal.governor(context),
) {
    /** Resolved per call so a model imported/reset in Settings takes effect. */
    val modelVersion: String get() = engine.modelVersion

    /** Model version + recipe fingerprint the rows are built under. */
    val indexFingerprint: String
        get() = EmbeddingFingerprint.indexLabel(engine.modelVersion, engine.fingerprint)

    suspend fun pendingCount(): Int =
        embeddingDao.pendingCount(modelVersion, EmbeddingRetry.MAX_ATTEMPTS)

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
        if (!EmbeddingFingerprint.invalidatesIndex(stored, current)) {
            if (stored == null) runCatching { settings.setEmbeddingIndexFingerprint(current) }
            return false
        }
        val cleared = runCatching {
            embeddingDao.clearAll()
            embeddingDao.clearAllFailures()
        }.isSuccess
        android.util.Log.d(
            TAG,
            "embedding recipe changed ($stored -> $current), cleared=$cleared",
        )
        runCatching { settings.setEmbeddingIndexFingerprint(current) }
        return cleared
    }

    suspend fun scanAll(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): EmbedSummary {
        if (!isAvailable()) return EmbedSummary(0, 0, 0)
        ensureIndexFingerprint()
        runCatching { embeddingDao.deleteStalePhotoEmbeddings() }
        // Rows written by an earlier build can hold degenerate vectors that the
        // pending query would never repair; drop them so they are recomputed.
        val purged = runCatching { purgeDegenerateRows() }.getOrDefault(0)
        if (purged > 0) {
            android.util.Log.d(TAG, "purged $purged degenerate embeddings")
        }
        val parked = runCatching { embeddingDao.failureCount() }.getOrDefault(0)
        if (parked > 0) android.util.Log.d(TAG, "parked embedding failures=$parked")
        val pendingIds = PagedIds.load { limit, offset ->
            embeddingDao.pendingPhotoIds(
                modelVersion = modelVersion,
                maxAttempts = EmbeddingRetry.MAX_ATTEMPTS,
                limit = limit,
                offset = offset,
            )
        }
        if (pendingIds.isEmpty()) return EmbedSummary(0, 0, 0)

        val workers = workerCount()
        val sessions = List(workers) {
            runCatching { engineFactory() }.getOrNull()
                ?: runCatching { engine.newSession() }.getOrNull()
                ?: engine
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
            return EmbedSummary(done, embedded.get(), failed.get())
        } finally {
            sessions.forEach { session -> runCatching { session.close() } }
        }
    }

    suspend fun embedPhoto(photoId: Long): Boolean = embedPhoto(photoId, engine)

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
                val vector = VectorMath.decodeFloat16(row.vector)
                if (!VectorMath.isUsableImageEmbedding(vector)) bad.add(row.photoId)
            }
            offset += page.size
            if (page.size < EMBEDDING_PURGE_PAGE) break
        }
        for (id in bad) runCatching { embeddingDao.deleteByPhoto(id) }
        return bad.size
    }

    private suspend fun embedPhoto(photoId: Long, session: EmbeddingEngine): Boolean =
        withContext(Dispatchers.IO) {
            val photo = photoDao.byId(photoId) ?: return@withContext false
            if (photo.isVideo || photo.backupOfPhotoId != null) return@withContext false
            val result = session.embedImage(context, uri(photo.id))
            if (!VectorMath.isUsableImageEmbedding(result.vector)) {
                // Thrown (not returned) so scanAll records a persisted failure.
                throw IllegalArgumentException("degenerate image embedding")
            }
            embeddingDao.upsertAll(
                listOf(
                    PhotoEmbeddingEntity(
                        photoId = photoId,
                        vector = VectorMath.encodeFloat16(result.vector),
                        dim = result.dim,
                        modelVersion = result.modelVersion,
                        indexedAtMs = System.currentTimeMillis(),
                    ),
                ),
            )
            // A later success clears the parked failure for this photo.
            runCatching { embeddingDao.clearFailure(photoId) }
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
     * Sequential on purpose: keeps CPU available for UI/search and avoids
     * multiple ONNX sessions in memory. Indexing is resumable/partial.
     */
    private fun workerCount(): Int = 1

    private companion object {
        const val TAG = "EmbeddingPipeline"
        const val EMBEDDING_PURGE_PAGE = 500
    }
}
