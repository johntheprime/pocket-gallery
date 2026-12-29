package com.pocketgallery.data.embedding

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * MobileCLIP-S0 ONNX Runtime engine (image + text). Fully offline.
 *
 * Loads the active model from [ClipModelStore]: the bundled assets
 * (`assets/models/...`) by default, or a validated custom bundle imported in
 * Settings → Advanced (image.onnx, text.onnx, tokenizer.json). Sessions reload
 * automatically when the active model version changes.
 */
class OnnxEmbeddingEngine(
    private val appContext: Context,
    /** Intra-op threads per inference call (1 for shared-session batch workers). */
    private val intraOpThreads: Int = DEFAULT_INTRA_OP_THREADS,
) : EmbeddingEngine {

    override val supportsConcurrentRuns: Boolean = true

    override val dim: Int get() = activeInfo()?.dim ?: ClipModelStore.BUNDLED_DIM

    override val modelVersion: String get() = activeInfo()?.version ?: MODEL_VERSION

    /**
     * Identity of the active model files + preprocessing/codec recipe. A
     * custom bundle adds its content-hash version so any replacement
     * invalidates rows even when sizes match.
     */
    override val fingerprint: String
        get() {
            val info = activeInfo() ?: return ""
            return EmbeddingFingerprint.compute(
                visionModelBytes = info.imageBytes,
                textModelBytes = info.textBytes,
                tokenizerBytes = info.tokenizerBytes,
                variant = if (info.custom) info.version else "",
                inputSize = info.inputSize,
            )
        }

    // Lazily create the ONNX Runtime environment: constructing the engine at
    // app startup must not load native runtime libraries before it is needed.
    private val env: OrtEnvironment? by lazy {
        try {
            OrtEnvironment.getEnvironment()
        } catch (_: Throwable) {
            null
        }
    }

    private val sessionLock = Any()
    @Volatile
    private var loadedVersion: String? = null
    @Volatile
    private var imageSession: OrtSession? = null
    @Volatile
    private var textSession: OrtSession? = null
    @Volatile
    private var tokenizer: ClipTokenizer? = null

    private fun activeInfo(): ClipModelInfo? =
        runCatching { ClipModelStore.activeInfo(appContext) }.getOrNull()

    override fun isAvailable(): Boolean = activeInfo() != null

    private fun sessionOptions(
        level: OrtSession.SessionOptions.OptLevel,
    ): OrtSession.SessionOptions =
        OrtSession.SessionOptions().apply {
            try { setIntraOpNumThreads(intraOpThreads) } catch (_: Throwable) {}
            try { setInterOpNumThreads(1) } catch (_: Throwable) {}
            try { setOptimizationLevel(level) } catch (_: Throwable) {}
        }

    /**
     * Graph optimizations fuse the decomposed GELU/LayerNorm patterns and
     * constant-fold the graph, which cuts shared-session batch throughput by
     * ~3x. A custom model that fails to load optimized keeps the previous
     * NO_OPT behavior instead of breaking indexing.
     */
    private fun createSession(e: OrtEnvironment, bytes: ByteArray): OrtSession {
        val optimized = runCatching {
            sessionOptions(OrtSession.SessionOptions.OptLevel.ALL_OPT).use {
                e.createSession(bytes, it)
            }
        }
        optimized.getOrNull()?.let { return it }
        if (optimized.isFailure) {
            Log.w(
                TAG,
                "ALL_OPT session failed, retrying NO_OPT: ${optimized.exceptionOrNull()?.message}",
            )
        }
        return sessionOptions(OrtSession.SessionOptions.OptLevel.NO_OPT).use {
            e.createSession(bytes, it)
        }
    }

    /** Drops cached sessions when the active model changed. Caller holds [sessionLock]. */
    private fun syncVersionLocked(): ClipModelInfo {
        val info = activeInfo() ?: error("No image embedding model asset found")
        if (loadedVersion != info.version) {
            closeLocked()
            loadedVersion = info.version
        }
        return info
    }

    private fun ensureImageSession(): OrtSession {
        imageSession?.let { return it }
        synchronized(sessionLock) {
            imageSession?.let { return it }
            syncVersionLocked()
            val e = env ?: error("ONNX Runtime unavailable")
            val bytes = ClipModelStore.loadImageBytes(appContext)
                ?: error("No image embedding model asset found")
            Log.d(TAG, "loading image model version=$loadedVersion")
            val session = createSession(e, bytes)
            imageSession = session
            return session
        }
    }

    private fun ensureTextSession(): OrtSession {
        textSession?.let { return it }
        synchronized(sessionLock) {
            textSession?.let { return it }
            syncVersionLocked()
            val e = env ?: error("ONNX Runtime unavailable")
            val bytes = ClipModelStore.loadTextBytes(appContext)
                ?: error("No text embedding model asset found")
            val session = createSession(e, bytes)
            textSession = session
            return session
        }
    }

    private fun ensureTokenizer(): ClipTokenizer {
        tokenizer?.let { return it }
        synchronized(sessionLock) {
            tokenizer?.let { return it }
            syncVersionLocked()
            val json = ClipModelStore.loadTokenizerJson(appContext)
                ?: error("No tokenizer asset found")
            val t = ClipTokenizer.fromJson(json)
            tokenizer = t
            return t
        }
    }

    /**
     * Decode + preprocess + encode. Runs on Dispatchers.IO (bounded at 64
     * threads) rather than Dispatchers.Default, whose cores-1 parallelism
     * capped a shared-session scan below its worker count.
     */
    override suspend fun embedImage(context: Context, uri: Uri): EmbeddingResult =
        withContext(Dispatchers.IO) {
            // Bundled model is 136x136; previously imported custom bundles keep
            // the input side length recorded at import time.
            val inputSize = activeInfo()?.inputSize ?: ImagePreprocessor.INPUT_SIZE
            val pixels = decodeAndPreprocess(context, uri, inputSize)
            embedPreprocessed(pixels, inputSize)
        }

    override suspend fun embedImagePreprocessed(rgbNchw: FloatArray, size: Int): EmbeddingResult =
        withContext(Dispatchers.Default) {
            embedPreprocessed(rgbNchw, size)
        }

    private fun embedPreprocessed(rgbNchw: FloatArray, size: Int): EmbeddingResult {
        var lastError: Throwable? = null
        repeat(MAX_IMAGE_ATTEMPTS) { attempt ->
            val outcome = runCatching { runImageOnce(rgbNchw, size) }
            outcome.getOrNull()?.let { return it }
            lastError = outcome.exceptionOrNull()
            Log.w(TAG, "image embed attempt ${attempt + 1} rejected: ${lastError?.message}")
        }
        throw lastError ?: IllegalStateException("Image embedding failed")
    }

    private fun runImageOnce(rgbNchw: FloatArray, size: Int): EmbeddingResult {
        val session = ensureImageSession()
        val e = env ?: error("ONNX Runtime unavailable")
        val inputName = session.inputNames.first()
        val shape = longArrayOf(1, 3, size.toLong(), size.toLong())
        OnnxTensor.createTensor(e, FloatBuffer.wrap(rgbNchw), shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val raw = result[0].value
                val vector = extractVector(raw)
                val norm = VectorMath.l2Norm(vector)
                // Reject vectors that are out of the expected magnitude range or
                // degenerate (a single blown-up component): storing them would
                // poison the index with vectors that match only each other.
                require(VectorMath.isUsableImageEmbedding(vector)) {
                    "Invalid image embedding (norm=$norm max=${vector.maxOfOrNull { kotlin.math.abs(it) }})"
                }
                return EmbeddingResult(
                    VectorMath.normalize(vector),
                    vector.size,
                    loadedVersion ?: modelVersion,
                )
            }
        }
    }

    override suspend fun embedText(text: String): EmbeddingResult = withContext(Dispatchers.Default) {
        val session = ensureTextSession()
        val e = env ?: error("ONNX Runtime unavailable")
        val tok = ensureTokenizer()
        val ids = tok.encode(text)
        val inputName = session.inputNames.first()
        val shape = longArrayOf(1, ids.size.toLong())
        val longs = LongArray(ids.size) { i -> ids[i].toLong() }
        OnnxTensor.createTensor(e, LongBuffer.wrap(longs), shape).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                val raw = result[0].value
                val vector = extractVector(raw)
                // Text embeddings are not unit length (norm ~10); only the
                // shape/dominance checks apply.
                require(VectorMath.isSaneEmbedding(vector)) { "Invalid text embedding" }
                return@withContext EmbeddingResult(
                    VectorMath.normalize(vector),
                    vector.size,
                    loadedVersion ?: modelVersion,
                )
            }
        }
    }

    private fun extractVector(value: Any?): FloatArray {
        return when (value) {
            is FloatArray -> value
            is Array<*> -> {
                val first = value.firstOrNull()
                when (first) {
                    is FloatArray -> first
                    is Array<*> -> (first.firstOrNull() as? FloatArray)
                        ?: error("Unexpected ONNX output shape")
                    else -> error("Unexpected ONNX output element: ${first?.javaClass}")
                }
            }
            else -> error("Unexpected ONNX output type: ${value?.javaClass}")
        }
    }

    private fun decodeAndPreprocess(context: Context, uri: Uri, inputSize: Int): FloatArray {
        // MediaStore/file URIs expose a seekable fd: decode bounds and the
        // subsampled bitmap from the same descriptor without opening the
        // content provider twice or copying multi-MB JPEGs into heap.
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        return if (pfd != null) {
            pfd.use { decodeFromFd(it.fileDescriptor, inputSize) }
        } else {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Cannot decode image: $uri")
            stream.use { decodeFromStream(it, inputSize) }
        }
    }

    private fun decodeFromFd(fd: java.io.FileDescriptor, inputSize: Int): FloatArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFileDescriptor(fd, null, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        require(srcW > 0 && srcH > 0) { "Cannot decode image" }
        val plan = ImagePreprocessor.plan(srcW, srcH, inputSize)
        val sample = sampleSizeFor(srcW, srcH, plan.scaledWidth, plan.scaledHeight)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFileDescriptor(fd, null, opts)
            ?: error("Cannot decode image")
        return cropAndNormalize(decoded, plan, inputSize)
    }

    private fun decodeFromStream(stream: java.io.InputStream, inputSize: Int): FloatArray {
        val bytes = stream.readBytes()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        require(srcW > 0 && srcH > 0) { "Cannot decode image" }
        val plan = ImagePreprocessor.plan(srcW, srcH, inputSize)
        val sample = sampleSizeFor(srcW, srcH, plan.scaledWidth, plan.scaledHeight)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: error("Cannot decode image")
        return cropAndNormalize(decoded, plan, inputSize)
    }

    /**
     * Center-crop the subsampled bitmap and scale straight to [inputSize] in a
     * single Skia pass instead of scaling the entire aspect-ratio bitmap first
     * and cropping afterwards.
     */
    private fun cropAndNormalize(
        decoded: Bitmap,
        plan: ImagePreprocessor.ResizePlan,
        inputSize: Int,
    ): FloatArray {
        try {
            val sx = decoded.width.toFloat() / plan.scaledWidth
            val sy = decoded.height.toFloat() / plan.scaledHeight
            val cx = (plan.cropX * sx).toInt().coerceIn(0, decoded.width - 1)
            val cy = (plan.cropY * sy).toInt().coerceIn(0, decoded.height - 1)
            val cw = (plan.cropSize * sx).toInt().coerceIn(1, decoded.width - cx)
            val ch = (plan.cropSize * sy).toInt().coerceIn(1, decoded.height - cy)
            val matrix = Matrix().apply {
                setScale(inputSize.toFloat() / cw, inputSize.toFloat() / ch)
            }
            val squared = Bitmap.createBitmap(decoded, cx, cy, cw, ch, matrix, true)
            try {
                val pixels = IntArray(inputSize * inputSize)
                squared.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
                return ImagePreprocessor.normalizeArgb(
                    pixels = pixels,
                    width = inputSize,
                    height = inputSize,
                    cropX = 0,
                    cropY = 0,
                    cropSize = inputSize,
                )
            } finally {
                if (squared !== decoded) squared.recycle()
            }
        } finally {
            decoded.recycle()
        }
    }

    private fun sampleSizeFor(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Int {
        var sample = 1
        while (srcW / (sample * 2) >= targetW && srcH / (sample * 2) >= targetH) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    override fun newSession(): EmbeddingEngine {
        // New instance with its own ONNX sessions (thread-safe per worker).
        return OnnxEmbeddingEngine(appContext, intraOpThreads)
    }

    override fun close() {
        synchronized(sessionLock) {
            closeLocked()
            loadedVersion = null
        }
    }

    private fun closeLocked() {
        runCatching { imageSession?.close() }
        imageSession = null
        runCatching { textSession?.close() }
        textSession = null
        tokenizer = null
    }

    companion object {
        private const val TAG = "OnnxEmbeddingEngine"
        // v7: bundled 136x136 static INT8 vision model replaces the 256x256
        // fp32 model; rows must be recomputed for the new input/embedding.
        const val MODEL_VERSION = "mobileclip-s0-136-v7"

        /** Threads for interactive calls (search query / single-photo embed). */
        const val DEFAULT_INTRA_OP_THREADS = 2

        /** Guard against a rare degenerate numeric result: recompute once. */
        private const val MAX_IMAGE_ATTEMPTS = 2
        val IMAGE_MODEL_CANDIDATES = listOf(
            "models/vision_model_fp16.onnx",
            "models/vision_model.onnx",
            "models/vision_model_int8.onnx",
            "models/vision_model_uint8.onnx",
        )
        const val TEXT_MODEL = "models/text_model_quantized.onnx"
        const val TOKENIZER = "models/tokenizer.json"
    }
}
