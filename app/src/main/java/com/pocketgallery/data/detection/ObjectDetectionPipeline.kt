package com.pocketgallery.data.detection

import android.content.Context
import android.net.Uri
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.PhotoObjectDao
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.settings.SettingsStore
import com.pocketgallery.data.thermal.DeviceThermal
import com.pocketgallery.data.thermal.ThermalGovernor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class ObjectSummary(
    val processed: Int,
    val photosWithObjects: Int,
    val objects: Int,
    val failed: Int,
)

/**
 * Background object-detection indexer for the optional YOLO model. Resumable
 * by construction (status row per photo), sequential to keep CPU available for
 * the UI/search. Model changes invalidate results via the detector version in
 * both the detection rows and the scan status.
 */
class ObjectDetectionPipeline(
    private val context: Context,
    private val detector: YoloDetector,
    private val photoDao: PhotoDao,
    private val objectDao: PhotoObjectDao,
    private val settings: SettingsStore,
    private val thermal: ThermalGovernor = DeviceThermal.governor(context),
) {
    val modelVersion: String? get() = YoloModelStore.activeInfo(context)?.version

    fun isAvailable(): Boolean = detector.isAvailable()

    suspend fun pendingCount(): Int {
        val version = modelVersion ?: return 0
        return objectDao.pendingCount(
            detectorVersion = version,
            maxAttempts = MAX_ATTEMPTS,
            heavyLines = settings.objectHeavyTextLines.first(),
        )
    }

    suspend fun clearIndex() = objectDao.clearAll()

    suspend fun scanAll(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): ObjectSummary {
        val version = modelVersion ?: return ObjectSummary(0, 0, 0, 0)
        if (!isAvailable()) return ObjectSummary(0, 0, 0, 0)
        val heavyLines = settings.objectHeavyTextLines.first()
        val pendingIds = PagedIds.load { limit, offset ->
            objectDao.pendingPhotoIds(
                detectorVersion = version,
                maxAttempts = MAX_ATTEMPTS,
                heavyLines = heavyLines,
                limit = limit,
                offset = offset,
            )
        }
        if (pendingIds.isEmpty()) return ObjectSummary(0, 0, 0, 0)
        return scanTargets(pendingIds, version, onProgress, isCancelled)
    }

    /**
     * Manual selection scan. Requires completed OCR (DONE or WATERMARK_ONLY,
     * including no-text photos), skipping selected photos that still need OCR.
     * Once OCR is done, manual selection intentionally bypasses the heavy-text
     * rule and re-scans every selected image, even if it already has a scan
     * row from the active detector version.
     */
    suspend fun scanSelected(
        photoIds: List<Long>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): ObjectSummary {
        val version = modelVersion ?: return ObjectSummary(0, 0, 0, 0)
        if (!isAvailable()) return ObjectSummary(0, 0, 0, 0)
        val targets = photoIds.distinct().filter { id ->
            val photo = withContext(Dispatchers.IO) { photoDao.byId(id) }
            photo != null && !photo.isVideo && photo.backupOfPhotoId == null &&
                OcrStatus.from(photo.ocrStatus).isComplete
        }
        if (targets.isEmpty()) return ObjectSummary(0, 0, 0, 0)
        return scanTargets(targets, version, onProgress, isCancelled)
    }

    private suspend fun scanTargets(
        photoIds: List<Long>,
        version: String,
        onProgress: (done: Int, total: Int) -> Unit,
        isCancelled: () -> Boolean,
    ): ObjectSummary {
        var processed = 0
        var withObjects = 0
        var objectCount = 0
        var failed = 0
        for (photoId in photoIds) {
            if (!thermal.ready(0, 1, isCancelled)) break
            if (!thermal.coolDown(processed > 0, 1, isCancelled)) break
            if (isCancelled()) break
            val ok = try {
                scanPhoto(photoId, version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w(TAG, "object scan failed photoId=$photoId: ${e.message}", e)
                runCatching {
                    withContext(Dispatchers.IO) {
                        objectDao.recordFailure(
                            photoId = photoId,
                            detectorVersion = version,
                            message = e.message ?: e.javaClass.simpleName,
                            nowMs = System.currentTimeMillis(),
                        )
                    }
                }
                failed += 1
                0
            }
            processed += 1
            if (ok > 0) {
                withObjects += 1
                objectCount += ok
            }
            onProgress(processed, photoIds.size)
        }
        return ObjectSummary(processed, withObjects, objectCount, failed)
    }

    /** Returns the number of detections stored for this photo. */
    private suspend fun scanPhoto(photoId: Long, version: String): Int =
        withContext(Dispatchers.IO) {
            val photo = photoDao.byId(photoId) ?: return@withContext 0
            if (photo.isVideo || photo.backupOfPhotoId != null) return@withContext 0
            if (!OcrStatus.from(photo.ocrStatus).isComplete) return@withContext 0
            val detections = detector.detect(context, uri(photo.id))
            objectDao.replaceForPhoto(
                photoId = photoId,
                detectorVersion = version,
                objects = detections,
                nowMs = System.currentTimeMillis(),
            )
            detections.size
        }

    private fun uri(photoId: Long): Uri =
        android.content.ContentUris.withAppendedId(
            android.provider.MediaStore.Files.getContentUri(
                android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY,
            ),
            photoId,
        )

    companion object {
        private const val TAG = "ObjectDetectionPipeline"
        const val MAX_ATTEMPTS = 3
    }
}
