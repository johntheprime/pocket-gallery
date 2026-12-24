package com.pocketgallery.data.ocr

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.dao.OcrLineDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.entity.OcrLineEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.model.StyleTag
import com.pocketgallery.data.search.SearchDocWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class ScanSummary(
    val processed: Int,
    val withText: Int,
    val watermarkOnly: Int,
    val failed: Int,
)

/**
 * Manual-only OCR pipeline (locked decision): "scan" processes all images
 * lacking results, resumable by construction (status is written before each
 * photo; stuck RUNNING rows are reset at scan start). Never automatic.
 */
class OcrPipeline(
    private val context: Context,
    private val engine: OcrEngine,
    private val photoDao: PhotoDao,
    private val ocrLineDao: OcrLineDao,
    private val docWriter: SearchDocWriter,
    /** Creates one isolated engine session per batch worker. */
    private val engineFactory: () -> OcrEngine = { engine },
) {
    /** Stored on every ocr_lines row. */
    val engineVersion: String = "${engine.version}/filter-${WatermarkFilter.FILTER_VERSION}"

    suspend fun pendingCount(): Int = photoDao.pendingOcrCount()

    /** Release the primary engine after a one-off recognition (not a scan). */
    fun close() {
        runCatching { engine.close() }
    }

    /**
     * Full pass over everything lacking OCR results. Returns per-photo
     * progress through [onProgress] (done, total). [isCancelled] is polled
     * before every photo so WorkManager's stop request ends the scan promptly.
     */
    suspend fun scanAll(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): ScanSummary {
        // A previous pass may have died mid-photo; RUNNING rows are fair game.
        for (chunk in photoDao.runningOcrIds().chunked(900)) {
            photoDao.setOcrStatus(chunk, OcrStatus.NOT_RUN.name)
        }
        // Snapshot ids before marking anything RUNNING: paging uses OFFSET, so
        // changing status mid-page would shift the queue and skip photos.
        val pendingIds = PagedIds.load { limit, offset ->
            photoDao.pendingOcrIds(limit, offset)
        }
        if (pendingIds.isEmpty()) return ScanSummary(0, 0, 0, 0)
        val pending = pendingIds.chunked(PagedIds.PAGE_SIZE)
            .flatMap { photoDao.byIds(it) }
        if (pending.isEmpty()) return ScanSummary(0, 0, 0, 0)

        val workers = workerCount()
        val sessions = List(workers) {
            runCatching { engineFactory() }.getOrNull()
                ?: runCatching { engine.newSession() }.getOrNull()
                ?: engine
        }
        val withText = AtomicInteger(0)
        val watermarkOnly = AtomicInteger(0)
        val failed = AtomicInteger(0)
        try {
            val done = ParallelBatch.forEach(
                items = pending,
                workers = workers,
                isCancelled = isCancelled,
                onProgress = onProgress,
            ) { worker, photo ->
                val status = try {
                    recognizePhoto(photo.id, sessions[worker])
                } catch (e: CancellationException) {
                    // Never swallow this: it is how a cancelled worker exits.
                    throw e
                } catch (e: Exception) {
                    OcrStatus.FAILED
                }
                when (status) {
                    OcrStatus.DONE -> withText.incrementAndGet()
                    OcrStatus.WATERMARK_ONLY -> watermarkOnly.incrementAndGet()
                    OcrStatus.FAILED -> failed.incrementAndGet()
                    else -> Unit
                }
            }
            return ScanSummary(done, withText.get(), watermarkOnly.get(), failed.get())
        } finally {
            // Sessions hold native models; always release them, including on
            // cancellation, so repeated scans don't leak memory.
            sessions.forEach { session ->
                runCatching { session.close() }
            }
        }
    }

    /**
     * OCR is IO/native-bound, so four workers overlap image decoding and model
     * inference. Low-RAM devices get two workers to avoid model pressure.
     */
    private fun workerCount(): Int {
        val lowRam =
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
        return if (lowRam) 2 else Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    }

    /**
     * OCR one photo, persist kept lines + normalized boxes, update status,
     * style tag and the FTS doc. Returns the resulting status.
     */
    suspend fun recognizePhoto(photoId: Long): OcrStatus = recognizePhoto(photoId, engine)

    private suspend fun recognizePhoto(photoId: Long, session: OcrEngine): OcrStatus =
        withContext(Dispatchers.IO) {
            val photo = photoDao.byId(photoId) ?: return@withContext OcrStatus.FAILED
            if (photo.isVideo) return@withContext OcrStatus.NOT_RUN

            photoDao.setOcrStatus(listOf(photoId), OcrStatus.RUNNING.name)
            try {
                val orientation = readOrientation(photo)
                val (displayedWidth, displayedHeight) =
                    BoxNormalizer.displayedSize(photo.width, photo.height, orientation)
                val result = session.recognize(
                    OcrInput(uri(photo), displayedWidth, displayedHeight),
                )
                val kept = WatermarkFilter.keep(result.lines, displayedWidth, displayedHeight)

                ocrLineDao.deleteByPhoto(photoId)
                if (kept.isNotEmpty()) {
                    ocrLineDao.insertAll(
                        kept.map { line ->
                            val nb = BoxNormalizer.normalize(
                                line.box,
                                displayedWidth,
                                displayedHeight,
                                orientation,
                            )
                            OcrLineEntity(
                                photoId = photoId,
                                lineIndex = line.lineIndex,
                                text = line.text,
                                language = line.language,
                                confidence = line.confidence,
                                boxLeft = nb.left,
                                boxTop = nb.top,
                                boxRight = nb.right,
                                boxBottom = nb.bottom,
                                displayRotation = orientation,
                                engineVersion = engineVersion,
                            )
                        },
                    )
                }
                val status = if (kept.isEmpty()) OcrStatus.WATERMARK_ONLY else OcrStatus.DONE
                photoDao.setOcrStatus(listOf(photoId), status.name)
                photoDao.setStyle(photoId, styleFor(kept.size, result.lines.size, photo))
                docWriter.writeOcrDoc(photoId, kept.map { it.text })
                status
            } catch (e: CancellationException) {
                // Cancelling mid-photo (cancel button / WorkManager stop) must
                // not leave the row stuck as RUNNING; return it to the queue.
                withContext(NonCancellable) {
                    photoDao.setOcrStatus(listOf(photoId), OcrStatus.NOT_RUN.name)
                }
                throw e
            } catch (e: Exception) {
                withContext(NonCancellable) {
                    photoDao.setOcrStatus(listOf(photoId), OcrStatus.FAILED.name)
                }
                throw e
            }
        }

    /** ≥3 kept lines = heavy text; 1–2 keep the screenshot hint if present. */
    private fun styleFor(kept: Int, raw: Int, photo: PhotoEntity): String = when {
        kept >= 3 -> StyleTag.HEAVY_TEXT.name
        kept in 1..2 ->
            if (photo.styleTag == StyleTag.SCREENSHOTISH.name) {
                photo.styleTag
            } else {
                StyleTag.PLAIN_PHOTO.name
            }
        raw > 0 -> StyleTag.WATERMARK_ONLY.name
        else -> StyleTag.PLAIN_PHOTO.name
    }

    private fun uri(photo: PhotoEntity): Uri =
        android.content.ContentUris.withAppendedId(
            android.provider.MediaStore.Files.getContentUri(
                android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY,
            ),
            photo.id,
        )

    private fun readOrientation(photo: PhotoEntity): Int = runCatching {
        context.contentResolver.openInputStream(uri(photo))?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED,
            )
        } ?: ExifInterface.ORIENTATION_UNDEFINED
    }.getOrDefault(ExifInterface.ORIENTATION_UNDEFINED)
}
