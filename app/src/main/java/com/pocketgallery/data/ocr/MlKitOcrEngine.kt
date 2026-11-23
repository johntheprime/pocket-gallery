package com.pocketgallery.data.ocr

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * Engine #1: ML Kit Chinese text recognition, BUNDLED model (no runtime
 * download — the app has no INTERNET permission). Proven to run offline on
 * China ROMs without Play Services (docs/CONTEXT.md §3).
 *
 * Each batch worker gets its own [TextRecognizer] via [newSession]: ML Kit
 * sessions are not shared across concurrent `process()` calls, and a separate
 * session is what lets a 10k-photo scan actually use four cores.
 */
class MlKitOcrEngine(private val context: Context) : OcrEngine {

    override val version: String = "mlkit-zh-16.0.1"

    private var recognizer: TextRecognizer? = null

    private fun recognizer(): TextRecognizer =
        recognizer ?: TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            .also { recognizer = it }

    override fun newSession(): OcrEngine = MlKitOcrEngine(context)

    override suspend fun recognize(input: OcrInput): OcrResult {
        val image = InputImage.fromFilePath(context, input.uri)
        val text = recognizer().process(image).await()
        val lines = ArrayList<OcrLineResult>()
        var index = 0
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val trimmed = line.text.trim()
                if (trimmed.isEmpty()) continue
                val box = line.boundingBox?.let {
                    OcrBox(it.left, it.top, it.right, it.bottom)
                } ?: OcrBox(0, 0, 0, 0)
                lines.add(
                    OcrLineResult(
                        text = trimmed,
                        // ML Kit exposes block-level language hints only.
                        language = null,
                        confidence = null,
                        box = box,
                        lineIndex = index++,
                    ),
                )
            }
        }
        return OcrResult(lines)
    }

    override fun close() {
        recognizer?.close()
        recognizer = null
    }
}
