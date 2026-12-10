package com.pocketgallery.data.embedding

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.dao.EmbeddingDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.entity.PhotoEmbeddingEntity
import com.pocketgallery.data.ocr.ParallelBatch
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
    /** Creates one isolated engine session per batch worker. */
    private val engineFactory: () -> EmbeddingEngine = { engine },
) {
    val modelVersion: String = engine.modelVersion

    suspend fun pendingCount(): Int = embeddingDao.pendingCount(modelVersion)

    fun isAvailable(): Boolean = engine.isAvailable()

    suspend fun scanAll(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): EmbedSummary {
        if (!isAvailable()) return EmbedSummary(0, 0, 0)
        runCatching { embeddingDao.deleteStalePhotoEmbeddings() }
        // Rows written by an earlier build can hold degenerate vectors that the
        // pending query would never repair; drop them so they are recomputed.
        val purged = runCatching { purgeDegenerateRows() }.getOrDefault(0)
        if (purged > 0) {
            android.util.Log.d(TAG, "purged $purged degenerate embeddings")
        }
        val pendingIds = PagedIds.load { limit, offset ->
            embeddingDao.pendingPhotoIds(modelVersion, limit, offset)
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
            ) { worker, photoId ->
                val ok = try {
                    embedPhoto(photoId, sessions[worker])
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w(TAG, "embed failed photoId=$photoId: ${e.message}", e)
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
                android.util.Log.w(TAG, "rejecting degenerate embedding photoId=$photoId")
                return@withContext false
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
            true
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
