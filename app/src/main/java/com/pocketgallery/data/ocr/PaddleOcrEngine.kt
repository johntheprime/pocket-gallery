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
 * Universal offline OCR engine: PaddleOCR PP-OCRv6 tiny detection +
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
        val modelVersion: String,
        val det: OrtSession,
        val rec: OrtSession,
        val dictionary: List<String>,
        /** Fixed first input dimension of the recognition model, or null when dynamic. */
        val recBatchLimit: Int,
        /** Model input height (32 for the bundled v6 model, 48 for imported legacy models). */
        val recHeight: Int,
        /** Recognition graph exports per-timestep ArgMax + max probability directly. */
        val recArgmax: Boolean,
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

        val candidates = ArrayList<RecCandidate>()
        for (box in detBoxes) {
            val left = (box.left * detToBitmapX).coerceIn(0f, (bitmapWidth - 1).toFloat())
            val top = (box.top * detToBitmapY).coerceIn(0f, (bitmapHeight - 1).toFloat())
            val right = (box.right * detToBitmapX).coerceIn(left + 1f, bitmapWidth.toFloat())
            val bottom = (box.bottom * detToBitmapY).coerceIn(top + 1f, bitmapHeight.toFloat())
            val cropLeft = floor(left).toInt().coerceIn(0, bitmapWidth - 1)
            val cropTop = floor(top).toInt().coerceIn(0, bitmapHeight - 1)
            val cropRight = ceil(right).toInt().coerceIn(cropLeft + 1, bitmapWidth)
            val cropBottom = ceil(bottom).toInt().coerceIn(cropTop + 1, bitmapHeight)
            if (cropRight - cropLeft < 2 || cropBottom - cropTop < 2) continue
            val displayBox = OcrBox(
                left = (left * displayScaleX).roundToInt().coerceIn(0, displayW),
                top = (top * displayScaleY).roundToInt().coerceIn(0, displayH),
                right = (right * displayScaleX).roundToInt().coerceIn(0, displayW),
                bottom = (bottom * displayScaleY).roundToInt().coerceIn(0, displayH),
            )
            if (displayBox.right <= displayBox.left || displayBox.bottom <= displayBox.top) continue
            val cropWidth = PaddlePreprocessor.recInputWidth(
                cropRight - cropLeft,
                cropBottom - cropTop,
                active.recHeight,
            )
            candidates.add(
                RecCandidate(
                    PaddlePreprocessor.RecCrop(
                        cropLeft,
                        cropTop,
                        cropRight,
                        cropBottom,
                        cropWidth,
                    ),
                    displayBox,
                ),
            )
        }

        val decoded = arrayOfNulls<PaddleOcrCtc.Result>(candidates.size)
        // Group similar crop widths together so one batch needs little right-padding.
        val order = candidates.indices.sortedBy { candidates[it].crop.width }
        val scratch = RecScratch()
        val batchLimit = REC_BATCH_SIZE.coerceAtMost(active.recBatchLimit)
        var position = 0
        while (position < order.size) {
            // Timeout/cancel must stop between batches instead of running
            // hundreds of native calls after the worker gave up.
            context.ensureActive()
            var end = minOf(order.size, position + batchLimit)
            val classCount = active.dictionary.size + 2
            while (end - position > 1) {
                val widest = candidates[order[end - 1]].crop.width
                val estimatedSteps = (widest + 15) / 8
                val estimatedFloats = (end - position).toLong() * estimatedSteps * classCount
                if (estimatedFloats <= MAX_REC_BATCH_FLOATS) break
                end--
            }
            val batchIndices = order.subList(position, end)
            position = end
            val crops = batchIndices.map { candidates[it].crop }
            val batch = PaddlePreprocessor.recBatchTensor(
                pixels,
                bitmapWidth,
                bitmapHeight,
                crops,
                active.recHeight,
            )
            val batchResults = try {
                runRecognitionBatch(active, env, batch, scratch)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One degenerate crop must never fail (and discard) the whole photo:
                // retry this small batch one crop at a time.
                crops.map { crop ->
                    try {
                        val single = PaddlePreprocessor.recBatchTensor(
                            pixels,
                            bitmapWidth,
                            bitmapHeight,
                            listOf(crop),
                            active.recHeight,
                        )
                        runRecognitionBatch(active, env, single, scratch).first()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            for (local in batchIndices.indices) {
                decoded[batchIndices[local]] = batchResults.getOrNull(local)
            }
        }

        val items = ArrayList<MiuiOcrItem>()
        for (index in candidates.indices) {
            val result = decoded[index] ?: continue
            val text = result.text
            if (text.isEmpty()) continue
            items.add(MiuiOcrItem(text, result.confidence, candidates[index].displayBox))
        }
        return OcrResult(MiuiLineBuilder.build(items))
    }

    private data class RecCandidate(
        val crop: PaddlePreprocessor.RecCrop,
        val displayBox: OcrBox,
    )

    private class RecScratch {
        var values: FloatArray = FloatArray(0)

        fun ensure(size: Int): FloatArray {
            if (values.size < size) values = FloatArray(size)
            return values
        }
    }

    private fun runRecognitionBatch(
        active: Sessions,
        env: OrtEnvironment,
        batch: PaddlePreprocessor.RecBatch,
        scratch: RecScratch,
    ): List<PaddleOcrCtc.Result?> {
        val count = batch.data.size / (3 * active.recHeight * batch.width)
        OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(batch.data),
            longArrayOf(
                count.toLong(),
                3,
                active.recHeight.toLong(),
                batch.width.toLong(),
            ),
        ).use { input ->
            active.rec.run(mapOf(active.rec.inputNames.first() to input)).use { result ->
                if (active.recArgmax) {
                    return decodeArgmaxResult(active, result, count)
                }
                val output = result[0] as? OnnxTensor
                    ?: throw IOException("unexpected recognition output type")
                val shape = output.info.shape
                val batchSize = shape?.getOrNull(0)?.takeIf { it > 0 }?.toInt() ?: count
                val classes = shape?.getOrNull(2)?.takeIf { it > 0 }?.toInt()
                    ?: (active.dictionary.size + 2)
                val buffer = output.floatBuffer
                val timeSteps = shape?.getOrNull(1)?.takeIf { it > 0 }?.toInt()
                    ?: (buffer.limit() / (batchSize * classes))
                val needed = batchSize * timeSteps * classes
                if (buffer.limit() < needed) {
                    throw IOException("unexpected recognition output size")
                }
                val values = scratch.ensure(needed)
                buffer.rewind()
                buffer.get(values, 0, needed)
                val results = ArrayList<PaddleOcrCtc.Result?>(batchSize)
                for (b in 0 until batchSize) {
                    results.add(
                        try {
                            PaddleOcrCtc.decode(
                                values,
                                b * timeSteps * classes,
                                timeSteps,
                                classes,
                                active.dictionary,
                            )
                        } catch (_: Exception) {
                            null
                        },
                    )
                }
                return results
            }
        }
    }

    /** Reads the compact [batch, timesteps] probability + class-index outputs. */
    private fun decodeArgmaxResult(
        active: Sessions,
        result: OrtSession.Result,
        count: Int,
    ): List<PaddleOcrCtc.Result?> {
        val probTensor = result[0] as? OnnxTensor
            ?: throw IOException("unexpected recognition probability output type")
        val indexTensor = result[1] as? OnnxTensor
            ?: throw IOException("unexpected recognition index output type")
        val shape = probTensor.info.shape
        val batchSize = shape?.getOrNull(0)?.takeIf { it > 0 }?.toInt() ?: count
        val timeSteps = shape?.getOrNull(1)?.takeIf { it > 0 }?.toInt()
            ?: throw IOException("unexpected recognition output shape")
        val needed = batchSize * timeSteps
        val probBuffer = probTensor.floatBuffer
        if (probBuffer.limit() < needed) {
            throw IOException("unexpected recognition probability output size")
        }
        val indexBuffer = indexTensor.longBuffer
        if (indexBuffer.limit() < needed) {
            throw IOException("unexpected recognition index output size")
        }
        val probs = FloatArray(needed)
        probBuffer.rewind()
        probBuffer.get(probs)
        val indices = LongArray(needed)
        indexBuffer.rewind()
        indexBuffer.get(indices)
        val results = ArrayList<PaddleOcrCtc.Result?>(batchSize)
        for (b in 0 until batchSize) {
            results.add(
                try {
                    PaddleOcrCtc.decodeArgmax(
                        indices,
                        probs,
                        b * timeSteps,
                        timeSteps,
                        active.dictionary,
                    )
                } catch (_: Exception) {
                    null
                },
            )
        }
        return results
    }

    private fun ensureSessions(): Sessions {
        sessions?.let { return it }
        synchronized(lock) {
            sessions?.let { return it }
            val version = PaddleModelStore.activeInfo(appContext).version
            val borrowed = synchronized(poolLock) {
                var found: Sessions? = null
                val iterator = pooledSessions.iterator()
                while (iterator.hasNext()) {
                    val candidate = iterator.next()
                    if (candidate.modelVersion == version) {
                        iterator.remove()
                        found = candidate
                        break
                    }
                }
                found
            }
            if (borrowed != null) {
                sessions = borrowed
                return borrowed
            }
            val env = OrtEnvironment.getEnvironment()
            val bundle = PaddleModelStore.loadBundle(appContext)
            val options = OrtSession.SessionOptions().apply {
                try {
                    // Half the cores (capped at four) keeps OCR on the fast cores
                    // without spreading one photo across little cores. The
                    // pipeline still runs two independent sessions in parallel.
                    val cores = Runtime.getRuntime().availableProcessors()
                    setIntraOpNumThreads((cores / 2).coerceIn(2, 4))
                    setInterOpNumThreads(1)
                } catch (_: Throwable) {
                }
            }
            var det: OrtSession? = null
            try {
                det = env.createSession(bundle.det, options)
                val rec = env.createSession(bundle.rec, options)
                val recInput = rec.inputInfo.values.firstOrNull()?.info as? TensorInfo
                val fixedBatch = recInput?.shape?.getOrNull(0)?.takeIf { it > 0 }?.toInt()
                val fixedHeight = recInput?.shape?.getOrNull(2)?.takeIf { it > 0 }?.toInt()
                val recOutputs = rec.outputInfo.values.mapNotNull { it.info as? TensorInfo }
                val recArgmax = recOutputs.size == 2 && recOutputs.all { it.shape?.size == 2 }
                val created = Sessions(
                    modelVersion = version,
                    det = det,
                    rec = rec,
                    dictionary = bundle.dictionary,
                    recBatchLimit = fixedBatch ?: Int.MAX_VALUE,
                    recHeight = fixedHeight ?: PaddlePreprocessor.REC_HEIGHT,
                    recArgmax = recArgmax,
                )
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

    /**
     * Return this engine's native sessions to the small process-wide pool so a
     * follow-up manual OCR / preview does not reload the models (~100 ms).
     * [discardSession] is used instead for sessions retired after a timeout.
     */
    override fun close() {
        synchronized(lock) {
            val current = sessions
            sessions = null
            if (current != null) {
                val pooled = synchronized(poolLock) {
                    if (pooledSessions.size < MAX_POOLED_SESSIONS &&
                        pooledSessions.none { it === current }
                    ) {
                        pooledSessions.add(current)
                        true
                    } else {
                        false
                    }
                }
                if (!pooled) closeNative(current)
            }
        }
    }

    /** Permanently close this engine's session (never return a poisoned one to the pool). */
    fun discardSession() {
        synchronized(lock) {
            val current = sessions
            sessions = null
            if (current != null) closeNative(current)
        }
    }

    private fun closeNative(current: Sessions) {
        runCatching { current.rec.close() }
        runCatching { current.det.close() }
    }

    companion object {
        /** Keep screenshots full-resolution but cap huge camera photos in memory. */
        private const val MAX_DECODE_SIDE = 2400
        /** Recognition crops per model call (PaddleOCR's default rec_batch_num is 6). */
        private const val REC_BATCH_SIZE = 4
        /** Upper bound for one recognition output scratch buffer (~48 MB). */
        private const val MAX_REC_BATCH_FLOATS = 12_000_000L
        /** Keep up to one primary + one batch-worker session warm between OCR runs. */
        private const val MAX_POOLED_SESSIONS = 2
        private val poolLock = Any()
        private val pooledSessions = ArrayList<Sessions>()

        /** Drop pooled native sessions after model import/reset. */
        fun clearSessionPool() {
            val old = synchronized(poolLock) {
                val copy = ArrayList(pooledSessions)
                pooledSessions.clear()
                copy
            }
            old.forEach { session ->
                runCatching { session.rec.close() }
                runCatching { session.det.close() }
            }
        }
    }
}
