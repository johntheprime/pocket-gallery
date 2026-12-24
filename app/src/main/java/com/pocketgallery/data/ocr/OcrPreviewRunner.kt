package com.pocketgallery.data.ocr

import android.content.ContentUris
import android.content.Context
import android.os.SystemClock
import android.provider.MediaStore
import com.pocketgallery.data.db.entity.PhotoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One non-destructive OCR run for the comparison sheet. [kept] already passed
 * [WatermarkFilter.keep] so a preview matches what persisting it would save.
 */
data class OcrPreview(
    val choice: OcrEngineChoice,
    val engineVersion: String,
    val kept: List<OcrLineResult>,
    val rawCount: Int,
    val durationMs: Long,
) {
    val lines: List<String> get() = kept.map { it.text }
    val averageConfidence: Float?
        get() = kept.mapNotNull { it.confidence }
            .takeIf { it.isNotEmpty() }
            ?.average()
            ?.toFloat()
}

/**
 * Runs one engine on one photo purely in memory: never writes ocr_lines,
 * photo status, style tags, or the search index. Timeout and cancellation are
 * honoured via [OcrTimeout] and the caller's coroutine scope.
 */
class OcrPreviewRunner(private val context: Context) {

    suspend fun run(
        photo: PhotoEntity,
        choice: OcrEngineChoice,
        timeoutMs: Long = OcrPipeline.PHOTO_TIMEOUT_MS,
    ): OcrPreview? {
        val appContext = context.applicationContext
        val resolved = OcrEngines.resolve(appContext, choice)
        val engine = OcrEngines.create(appContext, resolved)
        val startMs = SystemClock.elapsedRealtime()
        try {
            val uri = ContentUris.withAppendedId(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                photo.id,
            )
            val orientation = readOrientation(appContext, photo)
            val (displayedWidth, displayedHeight) =
                BoxNormalizer.displayedSize(photo.width, photo.height, orientation)
            val result = OcrTimeout.run(timeoutMs) {
                withContext(Dispatchers.IO) {
                    engine.recognize(OcrInput(uri, displayedWidth, displayedHeight))
                }
            } ?: return null
            val kept = WatermarkFilter.keep(result.lines, displayedWidth, displayedHeight)
            return OcrPreview(
                choice = resolved,
                engineVersion = "${engine.version}/filter-${WatermarkFilter.FILTER_VERSION}",
                kept = kept,
                rawCount = result.lines.size,
                durationMs = SystemClock.elapsedRealtime() - startMs,
            )
        } finally {
            runCatching { engine.close() }
        }
    }
}
