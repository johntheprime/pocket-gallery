package com.pocketgallery.data.ocr

import android.net.Uri

/**
 * Engine abstraction (locked decision, docs/CONTEXT.md §2): bundled PaddleOCR
 * is the default; ML Kit Chinese, Tesseract (deferred) and the experimental
 * MIUI-Paddle root engine (phase 5) slot in behind the same interface.
 */
interface OcrEngine {
    /** Engine identity stored on every ocr_lines row, e.g. "mlkit-zh-16.0.1". */
    val version: String

    suspend fun recognize(input: OcrInput): OcrResult

    /**
     * A separate instance for one batch worker. Engines that keep a recognizer
     * session (ML Kit) must override this so workers never share native state.
     */
    fun newSession(): OcrEngine = this

    /** Release a session created by [newSession]; no-op for stateless engines. */
    fun close() = Unit
}

data class OcrInput(
    val uri: Uri,
    /**
     * Dimensions of the *displayed* (EXIF-rotated) image, from MediaStore.
     * Engines see the same orientation, so boxes land in this space.
     */
    val width: Int,
    val height: Int,
)

data class OcrBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

data class OcrLineResult(
    val text: String,
    val language: String?,
    /** 0..1; null when the engine provides none. */
    val confidence: Float?,
    /** Box in the displayed image's pixel space ([OcrInput.width] × height). */
    val box: OcrBox,
    val lineIndex: Int,
)

data class OcrResult(
    val lines: List<OcrLineResult>,
)
