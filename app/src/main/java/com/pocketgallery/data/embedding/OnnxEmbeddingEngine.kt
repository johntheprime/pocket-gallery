package com.pocketgallery.data.embedding

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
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

    /** Sidecar row version (canonical HOG + ROI color/texture descriptors). */
    override val shapeFeatureVersion: String get() = TextureDescriptor.INDEX_VERSION

    override val currentGeneration: Long get() = ClipModelStore.currentGeneration()

    override val modelVersion: String get() = activeInfo()?.version ?: MODEL_VERSION

    /**
     * Identity of the active model files + preprocessing/codec/shape recipe. A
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
                dim = info.dim,
                shapeFeatureVersion = TextureDescriptor.INDEX_VERSION,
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
    private var loadedGeneration: Long = -1L
    @Volatile
    private var imageSession: OrtSession? = null
    @Volatile
    private var textSession: OrtSession? = null
    @Volatile
    private var tokenizer: ClipTokenizer? = null
    /** Tracks in-flight native session calls so [close] never frees an active session. */
    private var activeRuns = 0
    private var pendingClose = false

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

    /**
     * Waits for any in-flight runs using an outdated session to drain before
     * closing and rebinding [loadedVersion]. Guarantees a run is ALWAYS tagged
     * with the exact immutable version of the ORT session that produced it.
     * Caller holds [sessionLock].
     */
    /**
     * Drains in-flight runs whenever the store generation changes or close is
     * pending. Caller holds [sessionLock].
     */
    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun drainIfGenerationChangedLocked() {
        while (activeRuns > 0 && (pendingClose || (loadedGeneration >= 0L && loadedGeneration != ClipModelStore.currentGeneration()))) {
            pendingClose = true
            try {
                (sessionLock as java.lang.Object).wait(250L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("Interrupted while waiting for model session swap")
            }
        }
        if (pendingClose || (loadedGeneration >= 0L && loadedGeneration != ClipModelStore.currentGeneration())) {
            closeLocked()
            pendingClose = false
        }
    }

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun releaseRunLocked() {
        activeRuns--
        if (activeRuns == 0) {
            if (pendingClose) {
                closeLocked()
                pendingClose = false
            }
            (sessionLock as java.lang.Object).notifyAll()
        }
    }

    private fun <T> withImageSession(block: (OrtEnvironment, OrtSession, String, Long) -> T): T {
        val e: OrtEnvironment
        val session: OrtSession
        val version: String
        val generation: Long
        synchronized(sessionLock) {
            drainIfGenerationChangedLocked()
            e = env ?: error("ONNX Runtime unavailable")
            if (imageSession == null) {
                // Atomic snapshot under ClipModelStore readLock guarantees bytes and version/generation match.
                val snap = ClipModelStore.loadImageSnapshot(appContext)
                    ?: error("No image embedding model asset found")
                if (loadedGeneration >= 0L && loadedGeneration != snap.generation) {
                    closeLocked()
                }
                Log.d(TAG, "loading image model version=${snap.info.version} gen=${snap.generation}")
                imageSession = createSession(e, snap.bytes)
                loadedVersion = snap.info.version
                loadedGeneration = snap.generation
            }
            session = imageSession!!
            version = loadedVersion!!
            generation = loadedGeneration
            activeRuns++
        }
        try {
            return block(e, session, version, generation)
        } finally {
            synchronized(sessionLock) {
                releaseRunLocked()
            }
        }
    }

    private fun <T> withTextSession(block: (OrtEnvironment, OrtSession, ClipTokenizer, String, Long) -> T): T {
        val e: OrtEnvironment
        val session: OrtSession
        val tok: ClipTokenizer
        val version: String
        val generation: Long
        synchronized(sessionLock) {
            drainIfGenerationChangedLocked()
            e = env ?: error("ONNX Runtime unavailable")
            if (textSession == null || tokenizer == null) {
                val snap = ClipModelStore.loadTextSnapshot(appContext)
                    ?: error("No text embedding model asset found")
                if (loadedGeneration >= 0L && loadedGeneration != snap.generation) {
                    closeLocked()
                }
                textSession = createSession(e, snap.textBytes)
                tokenizer = ClipTokenizer.fromJson(snap.tokenizerJson)
                loadedVersion = snap.info.version
                loadedGeneration = snap.generation
            }
            session = textSession!!
            tok = tokenizer!!
            version = loadedVersion!!
            generation = loadedGeneration
            activeRuns++
        }
        try {
            return block(e, session, tok, version, generation)
        } finally {
            synchronized(sessionLock) {
                releaseRunLocked()
            }
        }
    }

    override suspend fun embedImage(context: Context, uri: Uri): EmbeddingResult =
        embedImageWithShape(context, uri).embedding

    /**
     * Single-decode path producing the MobileCLIP embedding, the canonical
     * foreground-ROI shape descriptor, and — for localized-object photos — a
     * second CLIP embedding of the foreground crop, without opening the image
     * twice.
     */
    override suspend fun embedImageWithShape(context: Context, uri: Uri): ImageIndexOutput =
        withContext(Dispatchers.IO) {
            val inputSize = activeInfo()?.inputSize ?: ImagePreprocessor.INPUT_SIZE
            val upright = decodeUpright(context, uri, inputSize)
            try {
                val prepared = prepareFromUpright(upright, inputSize)
                val embedding = embedPreprocessed(prepared.clipNchw, inputSize)
                val roiEmbedding = prepared.roiNchw?.let { roiNchw ->
                    // The ROI vector is a reranking aid only: a rare numeric
                    // rejection must not fail the whole photo embed.
                    runCatching { embedPreprocessed(roiNchw, inputSize) }
                        .onFailure {
                            Log.w(TAG, "ROI embed rejected: ${it.message}")
                        }
                        .getOrNull()
                }
                ImageIndexOutput(
                    embedding = embedding,
                    shape = prepared.shape,
                    roiEmbedding = roiEmbedding,
                    uprightWidth = upright.width,
                    uprightHeight = upright.height,
                )
            } finally {
                upright.recycle()
            }
        }

    /**
     * Region similarity query: decode the EXIF-upright image at a higher
     * resolution so small selections keep detail, crop the exact normalized
     * rectangle drawn by the user, then run the same CLIP + shape recipe as
     * the indexed full-photo vectors.
     */
    override suspend fun embedImageRegion(
        context: Context,
        uri: Uri,
        region: RegionCrop.NormRect,
    ): ImageIndexOutput? = withContext(Dispatchers.IO) {
        if (!region.valid) return@withContext null
        val inputSize = activeInfo()?.inputSize ?: ImagePreprocessor.INPUT_SIZE
        val upright = decodeUpright(context, uri, inputSize * REGION_DECODE_SCALE)
        try {
            val (l, t, r, b) = RegionCrop.pixelBounds(region, upright.width, upright.height)
            if (r - l < 2 || b - t < 2) return@withContext null
            val cropped = Bitmap.createBitmap(upright, l, t, r - l, b - t)
            try {
                val prepared = prepareFromUpright(cropped, inputSize)
                val embedding = embedPreprocessed(prepared.clipNchw, inputSize)
                ImageIndexOutput(
                    embedding = embedding,
                    shape = prepared.shape,
                    uprightWidth = upright.width,
                    uprightHeight = upright.height,
                )
            } finally {
                cropped.recycle()
            }
        } finally {
            upright.recycle()
        }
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

    private fun runImageOnce(rgbNchw: FloatArray, size: Int): EmbeddingResult =
        withImageSession { e, session, version, generation ->
            val inputName = session.inputNames.first()
            val shape = longArrayOf(1, 3, size.toLong(), size.toLong())
            OnnxTensor.createTensor(e, FloatBuffer.wrap(rgbNchw), shape).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { result ->
                    val raw = result[0].value
                    val vector = extractVector(raw)
                    val norm = VectorMath.l2Norm(vector)
                    require(VectorMath.isUsableImageEmbedding(vector)) {
                        "Invalid image embedding (norm=$norm max=${vector.maxOfOrNull { kotlin.math.abs(it) }})"
                    }
                    EmbeddingResult(
                        VectorMath.normalize(vector),
                        vector.size,
                        version,
                        generation,
                    )
                }
            }
        }

    override suspend fun embedText(text: String): EmbeddingResult = withContext(Dispatchers.Default) {
        withTextSession { e, session, tok, version, generation ->
            val ids = tok.encode(text)
            val inputName = session.inputNames.first()
            val shape = longArrayOf(1, ids.size.toLong())
            val longs = LongArray(ids.size) { i -> ids[i].toLong() }
            OnnxTensor.createTensor(e, LongBuffer.wrap(longs), shape).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { result ->
                    val raw = result[0].value
                    val vector = extractVector(raw)
                    require(VectorMath.isSaneEmbedding(vector)) { "Invalid text embedding" }
                    EmbeddingResult(
                        VectorMath.normalize(vector),
                        vector.size,
                        version,
                        generation,
                    )
                }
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

    private data class PreparedImage(
        val clipNchw: FloatArray,
        val shape: ShapeDescriptor.ShapeFeature,
        /** CLIP input for the foreground ROI crop, or null when gated off. */
        val roiNchw: FloatArray? = null,
    )

    private fun decodeUpright(context: Context, uri: Uri, shortSide: Int): Bitmap {
        val orientation = readExifOrientation(context, uri)
        val pfd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
        val decoded = if (pfd != null) {
            pfd.use { decodeBitmapFromFd(it.fileDescriptor, shortSide) }
        } else {
            val stream = context.contentResolver.openInputStream(uri)
                ?: error("Cannot decode image: $uri")
            stream.use { decodeBitmapFromStream(it, shortSide) }
        }
        return try {
            applyExifOrientation(decoded, orientation)
        } catch (t: Throwable) {
            if (!decoded.isRecycled) decoded.recycle()
            throw t
        }
    }

    private fun prepareFromUpright(upright: Bitmap, inputSize: Int): PreparedImage {
        val clipNchw = centerCropAndNormalize(upright, inputSize)
        val shape = extractShapeFromBitmap(upright)
        val roiNchw = shape.roiBounds
            ?.takeIf { shape.foregroundConfidence >= HybridSimilarityScorer.FOREGROUND_FLOOR }
            ?.let { roiCropNchw(upright, it, inputSize) }
        return PreparedImage(clipNchw = clipNchw, shape = shape, roiNchw = roiNchw)
    }

    /**
     * Crops the normalized foreground ROI box from the EXIF-upright bitmap and
     * builds the same CLIP NCHW input used for full photos (exact square crop
     * + scale in one Skia pass). Returns null for degenerate boxes.
     */
    private fun roiCropNchw(upright: Bitmap, bounds: FloatArray, inputSize: Int): FloatArray? {
        if (bounds.size < 4 || bounds.any { !it.isFinite() }) return null
        val l = (bounds[0] * upright.width).toInt().coerceIn(0, upright.width - 2)
        val t = (bounds[1] * upright.height).toInt().coerceIn(0, upright.height - 2)
        val r = (bounds[2] * upright.width).toInt().coerceIn(l + 2, upright.width)
        val b = (bounds[3] * upright.height).toInt().coerceIn(t + 2, upright.height)
        if (r - l < 8 || b - t < 8) return null
        val cropped = Bitmap.createBitmap(upright, l, t, r - l, b - t)
        return try {
            centerCropAndNormalize(cropped, inputSize)
        } finally {
            cropped.recycle()
        }
    }

    private fun readExifOrientation(context: Context, uri: Uri): Int =
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun decodeBitmapFromFd(fd: java.io.FileDescriptor, shortSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFileDescriptor(fd, null, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        require(srcW > 0 && srcH > 0) { "Cannot decode image" }
        val plan = ImagePreprocessor.plan(srcW, srcH, shortSide)
        val sample = sampleSizeFor(srcW, srcH, plan.scaledWidth, plan.scaledHeight)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFileDescriptor(fd, null, opts)
            ?: error("Cannot decode image")
    }

    private fun decodeBitmapFromStream(stream: java.io.InputStream, shortSide: Int): Bitmap {
        val bytes = stream.readBytes()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        require(srcW > 0 && srcH > 0) { "Cannot decode image" }
        val plan = ImagePreprocessor.plan(srcW, srcH, shortSide)
        val sample = sampleSizeFor(srcW, srcH, plan.scaledWidth, plan.scaledHeight)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: error("Cannot decode image")
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f); matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f); matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f); matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    /**
     * Exact aspect-preserving center square crop scaled straight to [inputSize]
     * in a single Skia pass (eliminates integer-rounding aspect stretch).
     */
    private fun centerCropAndNormalize(upright: Bitmap, inputSize: Int): FloatArray {
        val side = minOf(upright.width, upright.height).coerceAtLeast(1)
        val cx = ((upright.width - side) / 2).coerceIn(0, upright.width - 1)
        val cy = ((upright.height - side) / 2).coerceIn(0, upright.height - 1)
        val scale = inputSize.toFloat() / side.toFloat()
        val matrix = Matrix().apply { setScale(scale, scale) }
        val squared = Bitmap.createBitmap(upright, cx, cy, side, side, matrix, true)
        try {
            val w = squared.width
            val h = squared.height
            val finalBmp = if (w == inputSize && h == inputSize) {
                squared
            } else {
                Bitmap.createScaledBitmap(squared, inputSize, inputSize, true)
            }
            try {
                val pixels = IntArray(inputSize * inputSize)
                finalBmp.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
                return ImagePreprocessor.normalizeArgb(
                    pixels = pixels,
                    width = inputSize,
                    height = inputSize,
                    cropX = 0,
                    cropY = 0,
                    cropSize = inputSize,
                )
            } finally {
                if (finalBmp !== squared && finalBmp !== upright) finalBmp.recycle()
            }
        } finally {
            if (squared !== upright) squared.recycle()
        }
    }

    private fun extractShapeFromBitmap(upright: Bitmap): ShapeDescriptor.ShapeFeature {
        val (nw, nh) = ShapeDescriptor.workDimensions(upright.width, upright.height)
        val small = if (upright.width == nw && upright.height == nh) {
            upright
        } else {
            Bitmap.createScaledBitmap(upright, nw, nh, true)
        }
        try {
            val pixels = IntArray(nw * nh)
            small.getPixels(pixels, 0, nw, 0, 0, nw, nh)
            return ShapeDescriptor.extractFromArgb(pixels, nw, nh)
        } finally {
            if (small !== upright) small.recycle()
        }
    }

    private fun sampleSizeFor(srcW: Int, srcH: Int, targetW: Int, targetH: Int): Int {
        var sample = 1
        while (srcW / (sample * 2) >= targetW && srcH / (sample * 2) >= targetH) {
            sample *= 2
        }
        return sample.coerceAtLeast(1)
    }

    override fun newSession(): EmbeddingEngine = OnnxEmbeddingEngine(appContext, intraOpThreads)

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    override fun close() {
        synchronized(sessionLock) {
            pendingClose = true
            val deadlineNs = System.nanoTime() + CLOSE_DRAIN_TIMEOUT_NS
            while (activeRuns > 0) {
                val remainingMs = (deadlineNs - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0L) break
                try {
                    (sessionLock as java.lang.Object).wait(remainingMs.coerceAtMost(200L))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            if (activeRuns == 0) {
                closeLocked()
                pendingClose = false
            }
            (sessionLock as java.lang.Object).notifyAll()
        }
    }

    private fun closeLocked() {
        runCatching { imageSession?.close() }
        runCatching { textSession?.close() }
        imageSession = null
        textSession = null
        tokenizer = null
        loadedVersion = null
        loadedGeneration = -1L
    }

    companion object {
        private const val TAG = "OnnxEmbeddingEngine"
        // v8: EXIF-upright + exact square crop + alpha normalization + canonical shape sidecar.
        const val MODEL_VERSION = "mobileclip-s0-136-v8"

        /** Threads for interactive calls (search query / single-photo embed). */
        const val DEFAULT_INTRA_OP_THREADS = 2

        /** Guard against a rare degenerate numeric result: recompute once. */
        private const val MAX_IMAGE_ATTEMPTS = 2
        /** Decode short side multiplier for small rectangular region queries. */
        const val REGION_DECODE_SCALE = 4
        private const val CLOSE_DRAIN_TIMEOUT_NS = 5_000_000_000L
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
