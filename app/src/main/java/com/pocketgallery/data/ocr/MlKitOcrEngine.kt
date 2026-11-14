package com.pocketgallery.data.ocr

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * Engine #1: ML Kit Chinese text recognition, BUNDLED model (no runtime
 * download — the app has no INTERNET permission). Proven to run offline on
 * China ROMs without Play Services (docs/CONTEXT.md §3).
 */
class MlKitOcrEngine(private val context: Context) : OcrEngine {

    override val version: String = "mlkit-zh-16.0.1"

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognize(input: OcrInput): OcrResult {
        val image = InputImage.fromFilePath(context, input.uri)
        val text = recognizer.process(image).await()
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

    fun close() {
        recognizer.close()
    }
}
