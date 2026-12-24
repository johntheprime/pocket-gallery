package com.pocketgallery.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Universal offline OCR engine: PaddleOCR PP-OCRv5 mobile detection +
 * recognition models running on the app's existing ONNX Runtime. Works on
 * every phone without root and without network access.
 *
 * Models are bundled in `assets/paddleocr/`, or replaced by a validated custom
 * model set imported from Advanced settings (see [PaddleModelStore]).
 */
class PaddleOcrEngine(context: Context) : OcrEngine {

    private val appContext = context.applicationContext

    override val version: String = PaddleModelStore.activeInfo(appContext).version

    private class Sessions(
        val det: OrtSession,
        val rec: OrtSession,
        val dictionary: List<String>,
    )

    private val lock = Any()
    private var sessions: Sessions? = null

    override fun newSession(): OcrEngine = PaddleOcrEngine(appContext)

    override suspend fun recognize(input: OcrInput): OcrResult = withContext(Dispatchers.Default) {
        val bitmap = decodeBitmap(input.uri)
        val width = bitmap.width
        val height = bitmap.height
        val pixels = try {
            IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
        } finally {
            bitmap.recycle()
        }
        recognizePixels(pixels, width, height, input.width, input.height)
    }

    private fun decodeBitmap(uri: Uri): Bitmap {
        return try {
            val source = ImageDecoder.createSource(appContext.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val maxSide = max(info.size.width, info.size.height)
                if (maxSide > MAX_DECODE_SIDE) {
                    val sample = ceil(maxSide.toFloat() / MAX_DECODE_SIDE).toInt().coerceAtLeast(1)
                    decoder.setTargetSampleSize(sample)
                }
            }
        } catch (e: Exception) {
            throw IOException("cannot decode image for OCR: ${e.message}", e)
        }
    }

    private suspend fun recognizePixels(
        pixels: IntArray,
        bitmapWidth: Int,
        bitmapHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
    ): OcrResult {
        if (bitmapWidth <= 0 || bitmapHeight <= 0) return OcrResult(emptyList())
        val context = currentCoroutineContext()
        context.ensureActive()
        val active = ensureSessions()
        context.ensureActive()
        val env = OrtEnvironment.getEnvironment()
        val detSize = PaddlePreprocessor.detTargetSize(bitmapWidth, bitmapHeight)
        val detData = PaddlePreprocessor.detTensor(
            pixels,
            bitmapWidth,
            bitmapHeight,
            detSize.width,
            detSize.height,
        )

        val detBoxes: List<PaddleOcrDetector.Box>
        val detOutHeight: Int
        val detOutWidth: Int
        OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(detData),
            longArrayOf(1, 3, detSize.height.toLong(), detSize.width.toLong()),
        ).use { input ->
            active.det.run(mapOf(active.det.inputNames.first() to input)).use { result ->
                val output = result[0] as? OnnxTensor
                    ?: throw IOException("unexpected detection output type")
                val shape = output.info.shape
                detOutHeight = shape?.getOrNull(2)?.takeIf { it > 0 }?.toInt() ?: detSize.height
                detOutWidth = shape?.getOrNull(3)?.takeIf { it > 0 }?.toInt() ?: detSize.width
                val buffer = output.floatBuffer
                if (buffer.limit() < detOutWidth * detOutHeight) {
                    throw IOException("unexpected detection output size")
                }
                val probability = FloatArray(detOutWidth * detOutHeight)
                buffer.rewind()
                buffer.get(probability)
                detBoxes = PaddleOcrDetector.detect(probability, detOutWidth, detOutHeight)
            }
        }

        val detToBitmapX = bitmapWidth.toFloat() / detOutWidth
        val detToBitmapY = bitmapHeight.toFloat() / detOutHeight
        val displayScaleX = if (displayWidth > 0) displayWidth.toFloat() / bitmapWidth else 1f
        val displayScaleY = if (displayHeight > 0) displayHeight.toFloat() / bitmapHeight else 1f
        val displayW = if (displayWidth > 0) displayWidth else bitmapWidth
        val displayH = if (displayHeight > 0) displayHeight else bitmapHeight
        val items = ArrayList<MiuiOcrItem>()
        for (box in detBoxes) {
            // Timeout/cancel must stop between recognition boxes instead of
            // running hundreds of native calls after the worker gave up.
            context.ensureActive()
            val decodedText = try {
                val left = (box.left * detToBitmapX).coerceIn(0f, (bitmapWidth - 1).toFloat())
                val top = (box.top * detToBitmapY).coerceIn(0f, (bitmapHeight - 1).toFloat())
                val right = (box.right * detToBitmapX).coerceIn(left + 1f, bitmapWidth.toFloat())
                val bottom = (box.bottom * detToBitmapY).coerceIn(top + 1f, bitmapHeight.toFloat())
                val cropLeft = floor(left).toInt().coerceIn(0, bitmapWidth - 1)
                val cropTop = floor(top).toInt().coerceIn(0, bitmapHeight - 1)
                val cropRight = ceil(right).toInt().coerceIn(cropLeft + 1, bitmapWidth)
                val cropBottom = ceil(bottom).toInt().coerceIn(cropTop + 1, bitmapHeight)
                if (cropRight - cropLeft < 2 || cropBottom - cropTop < 2) continue

                val recInput = PaddlePreprocessor.recTensor(
                    pixels,
                    bitmapWidth,
                    bitmapHeight,
                    cropLeft,
                    cropTop,
                    cropRight,
                    cropBottom,
                )
                runRecognition(active, env, recInput)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One degenerate crop must never fail (and discard) the whole photo.
                continue
            }
            val text = decodedText.text
            if (text.isEmpty()) continue
            val left = (box.left * detToBitmapX).coerceIn(0f, (bitmapWidth - 1).toFloat())
            val top = (box.top * detToBitmapY).coerceIn(0f, (bitmapHeight - 1).toFloat())
            val right = (box.right * detToBitmapX).coerceIn(left + 1f, bitmapWidth.toFloat())
            val bottom = (box.bottom * detToBitmapY).coerceIn(top + 1f, bitmapHeight.toFloat())
            val displayBox = OcrBox(
                left = (left * displayScaleX).roundToInt().coerceIn(0, displayW),
                top = (top * displayScaleY).roundToInt().coerceIn(0, displayH),
                right = (right * displayScaleX).roundToInt().coerceIn(0, displayW),
                bottom = (bottom * displayScaleY).roundToInt().coerceIn(0, displayH),
            )
            if (displayBox.right <= displayBox.left || displayBox.bottom <= displayBox.top) continue
            items.add(MiuiOcrItem(text, decodedText.confidence, displayBox))
        }
        return OcrResult(MiuiLineBuilder.build(items))
    }

    private fun runRecognition(
        active: Sessions,
        env: OrtEnvironment,
        recInput: PaddlePreprocessor.RecInput,
    ): PaddleOcrCtc.Result {
        OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(recInput.data),
            longArrayOf(1, 3, PaddlePreprocessor.REC_HEIGHT.toLong(), recInput.width.toLong()),
        ).use { input ->
            active.rec.run(mapOf(active.rec.inputNames.first() to input)).use { result ->
                val output = result[0] as? OnnxTensor
                    ?: throw IOException("unexpected recognition output type")
                val shape = output.info.shape
                val classes = shape?.getOrNull(2)?.takeIf { it > 0 }?.toInt()
                    ?: (active.dictionary.size + 2)
                val buffer = output.floatBuffer
                val timeSteps = shape?.getOrNull(1)?.takeIf { it > 0 }?.toInt()
                    ?: (buffer.limit() / classes)
                return PaddleOcrCtc.decode(buffer, timeSteps, classes, active.dictionary)
            }
        }
    }

    private fun ensureSessions(): Sessions {
        sessions?.let { return it }
        synchronized(lock) {
            sessions?.let { return it }
            val env = OrtEnvironment.getEnvironment()
            val bundle = PaddleModelStore.loadBundle(appContext)
            val options = OrtSession.SessionOptions().apply {
                try {
                    setIntraOpNumThreads(2)
                    setInterOpNumThreads(1)
                } catch (_: Throwable) {
                }
            }
            var det: OrtSession? = null
            try {
                det = env.createSession(bundle.det, options)
                val rec = env.createSession(bundle.rec, options)
                val created = Sessions(det, rec, bundle.dictionary)
                sessions = created
                return created
            } catch (e: Exception) {
                runCatching { det?.close() }
                throw e
            } finally {
                runCatching { options.close() }
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            val current = sessions
            sessions = null
            if (current != null) {
                runCatching { current.rec.close() }
                runCatching { current.det.close() }
            }
        }
    }

    companion object {
        /** Keep screenshots full-resolution but cap huge camera photos in memory. */
        private const val MAX_DECODE_SIDE = 2400
    }
}
