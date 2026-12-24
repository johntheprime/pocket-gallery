package com.pocketgallery.data.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer

/**
 * On-device YOLO detector backed by the active [YoloModelStore] bundle.
 * Sessions and tokenizer-free preprocessing are reloaded automatically when
 * the imported model changes; inference is CPU-only and fully offline.
 */
class YoloDetector(private val appContext: Context) {

    private val env: OrtEnvironment? = try {
        OrtEnvironment.getEnvironment()
    } catch (_: Throwable) {
        null
    }

    private val lock = Any()
    @Volatile
    private var loadedVersion: String? = null
    @Volatile
    private var session: OrtSession? = null
    @Volatile
    private var labels: List<String> = emptyList()

    fun isAvailable(): Boolean = YoloModelStore.activeInfo(appContext) != null

    val version: String? get() = YoloModelStore.activeInfo(appContext)?.version

    private fun sessionOptions(): OrtSession.SessionOptions =
        OrtSession.SessionOptions().apply {
            try { setIntraOpNumThreads(2) } catch (_: Throwable) {}
            try { setInterOpNumThreads(1) } catch (_: Throwable) {}
            try { setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT) } catch (_: Throwable) {}
        }

    private fun ensureLoaded(): Pair<OrtSession, YoloModelBundle> {
        session?.let { current ->
            val info = YoloModelStore.activeInfo(appContext) ?: error("No YOLO model installed")
            if (loadedVersion == info.version) {
                return current to YoloModelBundle(info, ByteArray(0), labels)
            }
        }
        synchronized(lock) {
            val info = YoloModelStore.activeInfo(appContext) ?: error("No YOLO model installed")
            val existing = session
            if (existing != null && loadedVersion == info.version) {
                return existing to YoloModelBundle(info, ByteArray(0), labels)
            }
            closeLocked()
            val bundle = YoloModelStore.loadBundle(appContext)
                ?: error("No YOLO model installed")
            val e = env ?: error("ONNX Runtime unavailable")
            Log.d(TAG, "loading yolo model version=${info.version}")
            val created = e.createSession(bundle.modelBytes, sessionOptions())
            session = created
            loadedVersion = info.version
            labels = bundle.labels
            return created to bundle
        }
    }

    suspend fun detect(context: Context, uri: Uri): List<DetectedObject> =
        withContext(Dispatchers.Default) {
            val (ortSession, bundle) = ensureLoaded()
            val labels = if (bundle.labels.isEmpty()) this@YoloDetector.labels else bundle.labels
            val info = bundle.info
            val plan = decodePlan(context, uri, info)
            val bitmap = plan.bitmap
            try {
                val scaled = if (bitmap.width != plan.scaledW || bitmap.height != plan.scaledH) {
                    Bitmap.createScaledBitmap(bitmap, plan.scaledW, plan.scaledH, true)
                } else {
                    bitmap
                }
                val pixels = try {
                    IntArray(scaled.width * scaled.height).also {
                        scaled.getPixels(it, 0, scaled.width, 0, 0, scaled.width, scaled.height)
                    }
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                }
                val input = YoloPreprocess.toNchw(pixels, scaled.width, scaled.height, plan.letterbox)
                val e = env ?: error("ONNX Runtime unavailable")
                val inputName = ortSession.inputNames.first()
                val shape = longArrayOf(1, 3, info.inputHeight.toLong(), info.inputWidth.toLong())
                OnnxTensor.createTensor(e, FloatBuffer.wrap(input), shape).use { tensor ->
                    ortSession.run(mapOf(inputName to tensor)).use { result ->
                        val value = result[0]
                        val tensorInfo = value.info as? TensorInfo
                            ?: error("Unexpected YOLO output info")
                        val outputShape = tensorInfo.shape
                        if (outputShape.size != 3) {
                            error("Unexpected YOLO output shape: ${outputShape.joinToString("x")}")
                        }
                        val flat = flattenFloats(value.value)
                        val dim1 = outputShape[1].toInt()
                        val dim2 = outputShape[2].toInt()
                        return@withContext YoloPostprocess.decode(
                            output = flat,
                            dim1 = dim1,
                            dim2 = dim2,
                            labels = labels,
                            sourceWidth = plan.sourceW,
                            sourceHeight = plan.sourceH,
                            modelWidth = info.inputWidth,
                            modelHeight = info.inputHeight,
                        )
                    }
                }
            } finally {
                bitmap.recycle()
            }
        }

    private data class DecodePlan(
        val bitmap: Bitmap,
        val sourceW: Int,
        val sourceH: Int,
        val scaledW: Int,
        val scaledH: Int,
        val letterbox: YoloPreprocess.LetterboxPlan,
    )

    private fun decodePlan(context: Context, uri: Uri, info: YoloModelInfo): DecodePlan {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        }
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        require(srcW > 0 && srcH > 0) { "Cannot decode image: $uri" }
        var sample = 1
        val targetMax = maxOf(info.inputWidth, info.inputHeight)
        while (maxOf(srcW, srcH) / (sample * 2) >= targetMax * 2) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: error("Cannot decode image: $uri")
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val oriented = applyOrientation(raw, orientation)
        // Keep original orientation dimensions for normalizing boxes.
        val plan = YoloPreprocess.plan(oriented.width, oriented.height, info.inputWidth, info.inputHeight)
        return DecodePlan(
            bitmap = oriented,
            sourceW = oriented.width,
            sourceH = oriented.height,
            scaledW = plan.scaledWidth,
            scaledH = plan.scaledHeight,
            letterbox = plan,
        )
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f); matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f); matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val transformed = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (transformed !== bitmap) bitmap.recycle()
        return transformed
    }

    private fun flattenFloats(value: Any?): FloatArray {
        return when (value) {
            is FloatArray -> value
            is Array<*> -> {
                val total = countFloats(value)
                val out = FloatArray(total)
                var offset = fillFloats(value, out, 0)
                if (offset != total) out.copyOf(offset) else out
            }
            else -> error("Unexpected YOLO output type: ${value?.javaClass}")
        }
    }

    private fun countFloats(value: Any?): Int = when (value) {
        is FloatArray -> value.size
        is Array<*> -> value.sumOf { countFloats(it) }
        else -> 0
    }

    private fun fillFloats(value: Any?, out: FloatArray, offset: Int): Int {
        var index = offset
        when (value) {
            is FloatArray -> {
                for (x in value) {
                    if (index < out.size) out[index++] = x
                }
            }
            is Array<*> -> {
                for (item in value) index = fillFloats(item, out, index)
            }
        }
        return index
    }

    fun close() {
        synchronized(lock) {
            closeLocked()
            loadedVersion = null
        }
    }

    private fun closeLocked() {
        runCatching { session?.close() }
        session = null
        labels = emptyList()
    }

    private companion object {
        const val TAG = "YoloDetector"
    }
}
