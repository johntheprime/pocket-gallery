package com.pocketgallery.data.ocr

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
import com.pocketgallery.data.thermal.DeviceThermal
import com.pocketgallery.data.thermal.ThermalGovernor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class ScanSummary(
    val processed: Int,
    val withText: Int,
    val watermarkOnly: Int,
    val failed: Int,
    /** True when the scan stopped because no photo completed for [STALL_TIMEOUT_MS]. */
    val stalled: Boolean = false,
)

/**
 * Manual-only OCR pipeline (locked decision): "scan" processes all images
 * lacking results, resumable by construction (status is written before each
 * photo; stuck RUNNING rows are reset at scan start). Never automatic.
 *
 * Every photo is bounded by [PHOTO_TIMEOUT_MS] and the pass has an inactivity
 * watchdog: a single hung native model / undecodable file can never leave the
 * worker stuck forever. A timed-out session is discarded and replaced before
 * the worker takes its next photo.
 */
class OcrPipeline(
    private val context: Context?,
    private val engine: OcrEngine,
    private val photoDao: PhotoDao,
    private val ocrLineDao: OcrLineDao,
    private val docWriter: SearchDocWriter,
    /** Creates one isolated engine session per batch worker. */
    private val engineFactory: () -> OcrEngine = { engine.newSession() },
    private val photoTimeoutMs: Long = PHOTO_TIMEOUT_MS,
    private val sessionTimeoutMs: Long = SESSION_TIMEOUT_MS,
    private val stallTimeoutMs: Long = STALL_TIMEOUT_MS,
    private val orientationReader: (PhotoEntity) -> Int = { photo ->
        readOrientation(context, photo)
    },
    /** Bumped on sync so newly added photos jump ahead of the queue. */
    private val syncGeneration: suspend () -> Long = { 0L },
    private val thermal: ThermalGovernor = DeviceThermal.governor(context),
) {
    /** Stored on every ocr_lines row. */
    val engineVersion: String = "${engine.version}/filter-${WatermarkFilter.FILTER_VERSION}"

    suspend fun pendingCount(): Int = photoDao.pendingOcrCount()

    /** Release the primary engine after a one-off recognition (not a scan). */
    fun close() {
        runCatching { engine.close() }
    }

    /**
     * Full pass over everything lacking OCR results, newest photo first.
     * The queue is refreshed from the DB as the pass progresses, so photos
     * added by a sync mid-scan jump ahead of the older backlog.
     *
     * [isCancelled] is polled before every photo and by the stall watchdog so
     * WorkManager's stop request ends the scan promptly.
     */
    suspend fun scanAll(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
        /** Keeps worker stall watchdogs alive while thermal throttling waits. */
        onCooling: () -> Unit = {},
    ): ScanSummary {
        // A previous pass may have died mid-photo; RUNNING rows are fair game.
        for (chunk in photoDao.runningOcrIds().chunked(900)) {
            photoDao.setOcrStatus(chunk, OcrStatus.NOT_RUN.name)
        }
        val queue = OcrQueue(
            refreshEvery = QUEUE_REFRESH_EVERY,
            generation = syncGeneration,
        )
        if (loadPendingIds().isEmpty()) return ScanSummary(0, 0, 0, 0)
        queue.refresh { loadPendingIds() }

        val sessions = ArrayList<OcrEngine>()
        sessions.add(engine) // primary engine is dedicated to worker 0
        repeat((workerCount() - 1).coerceAtLeast(0)) {
            val created = OcrTimeout.run(sessionTimeoutMs) {
                withContext(Dispatchers.IO) { runCatching { engineFactory() }.getOrNull() }
            }
            if (created != null) sessions.add(created)
        }
        val withText = AtomicInteger(0)
        val watermarkOnly = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val stalled = AtomicBoolean(false)
        val lastProgressMs = AtomicLong(System.currentTimeMillis())
        val total = queue.initialSize

        try {
            val done = coroutineScope {
                val watchdog = launch(Dispatchers.Default) {
                    while (isActive && !stalled.get()) {
                        delay(WATCHDOG_CHECK_MS)
                        if (System.currentTimeMillis() - lastProgressMs.get() >= stallTimeoutMs) {
                            stalled.set(true)
                        }
                    }
                }
                try {
                    ParallelBatch.pull(
                        workers = sessions.size,
                        isCancelled = { isCancelled() || stalled.get() },
                        onProgress = { d ->
                            lastProgressMs.set(System.currentTimeMillis())
                            onProgress(d, maxOf(total, d))
                        },
                        thermal = thermal,
                        onWait = {
                            lastProgressMs.set(System.currentTimeMillis())
                            onCooling()
                        },
                        next = {
                            val id = queue.next { loadPendingIds() }
                            if (id != null) lastProgressMs.set(System.currentTimeMillis())
                            id
                        },
                    ) { worker, photoId ->
                        val session = synchronized(sessions) { sessions[worker] }
                        val outcome = try {
                            recognizePhotoOutcome(photoId, session)
                        } catch (e: CancellationException) {
                            // Never swallow real cancellation: it ends the worker.
                            throw e
                        } catch (e: Exception) {
                            PhotoOutcome(OcrStatus.FAILED, timedOut = false)
                        }
                        when (outcome.status) {
                            OcrStatus.DONE -> withText.incrementAndGet()
                            OcrStatus.WATERMARK_ONLY -> watermarkOnly.incrementAndGet()
                            OcrStatus.FAILED -> failed.incrementAndGet()
                            else -> Unit
                        }
                        if (outcome.timedOut) {
                            // A hung native call can keep its thread blocked even
                            // after the coroutine timed out; retire this session
                            // so the worker gets a fresh one for the next photo.
                            retireSession(worker, sessions)
                        }
                        queue.complete(photoId)
                    }
                } finally {
                    watchdog.cancel()
                }
            }
            return ScanSummary(done, withText.get(), watermarkOnly.get(), failed.get(), stalled.get())
        } finally {
            // Sessions hold native models; always release them, including on
            // cancellation, so repeated scans don't leak memory.
            sessions.forEach { session ->
                val thread = Thread({ runCatching { session.close() } }, "ocr-session-close")
                thread.isDaemon = true
                thread.start()
            }
        }
    }

    /**
     * Close a poisoned session without blocking the scan on a hung native close.
     * Never falls back to the primary [engine]: workers must not share native
     * state, and replacement creation is bounded.
     */
    private suspend fun retireSession(worker: Int, sessions: ArrayList<OcrEngine>) {
        val old = synchronized(sessions) { sessions[worker] }
        val closer = Thread({
            runCatching {
                if (old is PaddleOcrEngine) old.discardSession() else old.close()
            }
        }, "ocr-retire-session")
        closer.isDaemon = true
        closer.start()
        closer.join(SESSION_CLOSE_WAIT_MS)
        val replacement = OcrTimeout.run(sessionTimeoutMs) {
            withContext(Dispatchers.IO) { runCatching { engineFactory() }.getOrNull() }
        } ?: engine.newSession()
        synchronized(sessions) { sessions[worker] = replacement }
    }

    private suspend fun loadPendingIds(): List<Long> = PagedIds.load { limit, offset ->
        photoDao.pendingOcrIds(limit, offset)
    }

    /**
     * Two sessions are the ceiling: each model session already runs adaptive
     * intra-op threads (half the cores, capped at four), so more OCR workers
     * oversubscribed the CPU and heated the phone. The thermal governor drops
     * to one worker and adds cooldowns once Android reports thermal pressure,
     * while still using both sessions on cool devices.
     */
    private fun workerCount(): Int = MAX_OCR_WORKERS

    /** OCR one photo, persist kept lines + normalized boxes, update status. */
    suspend fun recognizePhoto(photoId: Long): OcrStatus =
        recognizePhotoOutcome(photoId, engine).status

    private data class PhotoOutcome(val status: OcrStatus, val timedOut: Boolean)

    private suspend fun recognizePhotoOutcome(
        photoId: Long,
        session: OcrEngine,
    ): PhotoOutcome {
        val timedOutFlag = AtomicBoolean(false)
        val status = OcrTimeout.run(
            timeoutMs = photoTimeoutMs,
            onTimeout = {
                timedOutFlag.set(true)
                android.util.Log.w(TAG, "OCR timed out after ${photoTimeoutMs}ms on photo $photoId")
                withContext(NonCancellable) {
                    photoDao.setOcrStatus(listOf(photoId), OcrStatus.FAILED.name)
                }
            },
        ) { recognizePhotoInner(photoId, session, timedOutFlag) }
        return PhotoOutcome(status ?: OcrStatus.FAILED, timedOut = status == null)
    }

    private suspend fun recognizePhotoInner(
        photoId: Long,
        session: OcrEngine,
        timedOutFlag: AtomicBoolean,
    ): OcrStatus =
        withContext(Dispatchers.IO) {
            val photo = photoDao.byId(photoId) ?: return@withContext OcrStatus.FAILED
            if (photo.isVideo) return@withContext OcrStatus.NOT_RUN

            photoDao.setOcrStatus(listOf(photoId), OcrStatus.RUNNING.name)
            try {
                val orientation = orientationReader(photo)
                val (displayedWidth, displayedHeight) =
                    BoxNormalizer.displayedSize(photo.width, photo.height, orientation)
                val result = session.recognize(
                    OcrInput(uri(photo), displayedWidth, displayedHeight),
                )
                // Never let a late/zombie completion write results after timeout.
                coroutineContext.ensureActive()
                val kept = WatermarkFilter.keep(result.lines, displayedWidth, displayedHeight)
                writeResult(photo, orientation, kept, result.lines.size, engineVersion)
            } catch (e: CancellationException) {
                // User cancellation returns the row to the queue; a timeout
                // keeps the FAILED status written by onTimeout (never loops).
                val status = if (timedOutFlag.get()) OcrStatus.FAILED else OcrStatus.NOT_RUN
                withContext(NonCancellable) {
                    photoDao.setOcrStatus(listOf(photoId), status.name)
                }
                throw e
            } catch (e: Exception) {
                android.util.Log.w(TAG, "OCR failed on photo $photoId: ${e.message}")
                withContext(NonCancellable) {
                    photoDao.setOcrStatus(listOf(photoId), OcrStatus.FAILED.name)
                }
                throw e
            }
        }

    /**
     * Persists an already-computed (preview) OCR result for a photo without
     * re-running recognition, writing the same rows/status/style/search doc
     * as a fresh run of this pipeline's engine.
     */
    suspend fun persistResult(
        photoId: Long,
        kept: List<OcrLineResult>,
        rawCount: Int,
    ): OcrStatus = withContext(Dispatchers.IO) {
        val photo = photoDao.byId(photoId) ?: return@withContext OcrStatus.FAILED
        if (photo.isVideo) return@withContext OcrStatus.NOT_RUN
        val orientation = orientationReader(photo)
        writeResult(photo, orientation, kept, rawCount, engineVersion)
    }

    private suspend fun writeResult(
        photo: PhotoEntity,
        orientation: Int,
        kept: List<OcrLineResult>,
        rawCount: Int,
        versionTag: String,
    ): OcrStatus {
        val photoId = photo.id
        val (displayedWidth, displayedHeight) =
            BoxNormalizer.displayedSize(photo.width, photo.height, orientation)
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
                        engineVersion = versionTag,
                    )
                },
            )
        }
        // Every engine writes through this method. An empty result (zero kept
        // lines, whether from no text at all or watermark filtering) still
        // completes OCR as WATERMARK_ONLY so object detection can treat the
        // photo as OCR-ready.
        val status = if (kept.isEmpty()) OcrStatus.WATERMARK_ONLY else OcrStatus.DONE
        photoDao.setOcrStatus(listOf(photoId), status.name)
        photoDao.setStyle(photoId, styleFor(kept.size, rawCount, photo))
        docWriter.writeOcrDoc(photoId, kept.map { it.text })
        return status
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

    companion object {
        private const val TAG = "PocketGalleryOCR"
        const val MAX_OCR_WORKERS = 2
        /** Upper bound for a single photo; prevents one bad image from hanging a scan. */
        const val PHOTO_TIMEOUT_MS = 60_000L
        const val SESSION_TIMEOUT_MS = 30_000L
        const val SESSION_CLOSE_WAIT_MS = 1_000L
        /** No completion for 3 minutes means the workers stalled; stop cleanly. */
        const val STALL_TIMEOUT_MS = 180_000L
        const val WATCHDOG_CHECK_MS = 10_000L
        const val QUEUE_REFRESH_EVERY = 16
    }
}

internal fun readOrientation(context: Context?, photo: PhotoEntity): Int {
    val resolver = context?.contentResolver ?: return ExifInterface.ORIENTATION_UNDEFINED
    val photoId = photo.id
    val uri = android.content.ContentUris.withAppendedId(
        android.provider.MediaStore.Files.getContentUri(
            android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY,
        ),
        photoId,
    )
    return runCatching {
        resolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED,
            )
        } ?: ExifInterface.ORIENTATION_UNDEFINED
    }.getOrDefault(ExifInterface.ORIENTATION_UNDEFINED)
}
