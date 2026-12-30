package com.pocketgallery.data.embedding

import android.content.Context
import android.net.Uri
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write
import ai.onnxruntime.TensorInfo
import com.pocketgallery.data.models.ModelArchive
import java.io.File
import java.io.IOException

/** Active semantic model shown in Settings and stored on embedding rows. */
data class ClipModelInfo(
    val custom: Boolean,
    val label: String,
    /** Token persisted on embedding rows; changing it invalidates old vectors. */
    val version: String,
    val dim: Int,
    val inputSize: Int,
    val imageBytes: Long,
    val textBytes: Long,
    val tokenizerBytes: Long,
)

/** One loaded image/text/tokenizer triple for an ONNX session pair. */
class ClipModelBundle(
    val info: ClipModelInfo,
    val imageBytes: ByteArray,
    val textBytes: ByteArray,
    val tokenizerJson: String,
)

/**
 * Bundled MobileCLIP-S0 model (`assets/models/vision_model*.onnx`,
 * `text_model_quantized.onnx`, `tokenizer.json`) with an optional validated
 * custom bundle under `filesDir/clip_model/`.
 *
 * A custom bundle is a `.zip` with `image.onnx`, `text.onnx` and
 * `tokenizer.json`. New imports must take RGB float32 `1x3x136x136` (matching
 * the bundled preprocessing contract in [ImagePreprocessor]), the text tower
 * int64 token ids, and both towers must emit the same static embedding
 * dimension. Bundles imported by older builds keep the input size recorded at
 * import time. Only a complete, validated bundle swaps in; a failed import
 * leaves the active model untouched.
 */
/** Atomically loaded image model bytes paired with the exact version & generation they came from. */
data class ClipImageSnapshot(
    val info: ClipModelInfo,
    val bytes: ByteArray,
    val generation: Long,
)

/** Atomically loaded text model + tokenizer paired with the exact version & generation they came from. */
data class ClipTextSnapshot(
    val info: ClipModelInfo,
    val textBytes: ByteArray,
    val tokenizerJson: String,
    val generation: Long,
)

object ClipModelStore {
    private val storeLock = ReentrantReadWriteLock()
    private val generationCounter = AtomicLong(0L)

    /** Monotonic generation incremented under the write lock on every model import/reset. */
    fun currentGeneration(): Long = generationCounter.get()


    const val CUSTOM_DIR = "clip_model"
    const val IMAGE_FILE = "image.onnx"
    const val TEXT_FILE = "text.onnx"
    const val TOKENIZER_FILE = "tokenizer.json"
    private const val LABEL_FILE = "label.txt"
    private const val VERSION_FILE = "version.txt"
    private const val DIM_FILE = "dim.txt"
    private const val INPUT_FILE = "input.txt"

    const val BUNDLED_LABEL = "MobileCLIP-S0"
    const val BUNDLED_VERSION = OnnxEmbeddingEngine.MODEL_VERSION
    const val BUNDLED_DIM = 512
    const val BUNDLED_INPUT = ImagePreprocessor.INPUT_SIZE

    private const val MAX_IMAGE_BYTES = 256L * 1024 * 1024
    private const val MAX_TEXT_BYTES = 256L * 1024 * 1024
    private const val MAX_TOKENIZER_BYTES = 16L * 1024 * 1024

    /** Active model, or null when even the bundled assets are missing. */
    fun activeInfo(context: Context): ClipModelInfo? = storeLock.read {
        activeInfoLocked(context.applicationContext)
    }

    private fun activeInfoLocked(appContext: Context): ClipModelInfo? {
        customInfo(appContext)?.let { return it }
        val imageAsset = OnnxEmbeddingEngine.IMAGE_MODEL_CANDIDATES.firstOrNull {
            ModelArchive.assetLength(appContext, it) > 0
        } ?: return null
        val textBytes = ModelArchive.assetLength(appContext, OnnxEmbeddingEngine.TEXT_MODEL)
        val tokenizerBytes = ModelArchive.assetLength(appContext, OnnxEmbeddingEngine.TOKENIZER)
        if (textBytes <= 0 || tokenizerBytes <= 0) return null
        return ClipModelInfo(
            custom = false,
            label = BUNDLED_LABEL,
            version = BUNDLED_VERSION,
            dim = BUNDLED_DIM,
            inputSize = BUNDLED_INPUT,
            imageBytes = ModelArchive.assetLength(appContext, imageAsset),
            textBytes = textBytes,
            tokenizerBytes = tokenizerBytes,
        )
    }

    fun loadImageSnapshot(context: Context): ClipImageSnapshot? = storeLock.read {
        val appContext = context.applicationContext
        val info = activeInfoLocked(appContext) ?: return@read null
        val gen = generationCounter.get()
        val bytes = if (info.custom) {
            File(customDir(appContext), IMAGE_FILE).readBytes()
        } else {
            val asset = OnnxEmbeddingEngine.IMAGE_MODEL_CANDIDATES.firstOrNull {
                ModelArchive.assetLength(appContext, it) > 0
            } ?: return@read null
            appContext.assets.open(asset).use { it.readBytes() }
        }
        ClipImageSnapshot(info = info, bytes = bytes, generation = gen)
    }

    fun loadTextSnapshot(context: Context): ClipTextSnapshot? = storeLock.read {
        val appContext = context.applicationContext
        val info = activeInfoLocked(appContext) ?: return@read null
        val gen = generationCounter.get()
        val textBytes: ByteArray
        val tokenizerJson: String
        if (info.custom) {
            val dir = customDir(appContext)
            textBytes = File(dir, TEXT_FILE).readBytes()
            tokenizerJson = File(dir, TOKENIZER_FILE).readText()
        } else {
            textBytes = appContext.assets.open(OnnxEmbeddingEngine.TEXT_MODEL).use { it.readBytes() }
            tokenizerJson = appContext.assets.open(OnnxEmbeddingEngine.TOKENIZER)
                .bufferedReader().use { it.readText() }
        }
        ClipTextSnapshot(info = info, textBytes = textBytes, tokenizerJson = tokenizerJson, generation = gen)
    }

    fun loadBundle(context: Context): ClipModelBundle? = storeLock.read {
        val info = activeInfoLocked(context.applicationContext) ?: return@read null
        val appContext = context.applicationContext
        return if (info.custom) {
            val dir = customDir(appContext)
            ClipModelBundle(
                info = info,
                imageBytes = File(dir, IMAGE_FILE).readBytes(),
                textBytes = File(dir, TEXT_FILE).readBytes(),
                tokenizerJson = File(dir, TOKENIZER_FILE).readText(),
            )
        } else {
            val imageAsset = OnnxEmbeddingEngine.IMAGE_MODEL_CANDIDATES.firstOrNull {
                ModelArchive.assetLength(appContext, it) > 0
            } ?: return null
            ClipModelBundle(
                info = info,
                imageBytes = appContext.assets.open(imageAsset).use { it.readBytes() },
                textBytes = appContext.assets.open(OnnxEmbeddingEngine.TEXT_MODEL).use { it.readBytes() },
                tokenizerJson = appContext.assets.open(OnnxEmbeddingEngine.TOKENIZER)
                    .bufferedReader().use { it.readText() },
            )
        }
    }

    fun isUsingCustomModel(context: Context): Boolean =
        customInfo(context.applicationContext) != null

    /**
     * Validate and install a user-selected `.zip` bundle. The active model
     * stays unchanged if any check fails.
     */
    fun importZip(context: Context, uri: Uri): ClipModelInfo {
        val appContext = context.applicationContext
        val label = ModelArchive.displayLabel(appContext, uri).take(60)
        val work = File(appContext.cacheDir, "clip_import_${System.nanoTime()}")
        try {
            val files = ModelArchive.extract(
                context = appContext,
                uri = uri,
                workDir = work,
                limits = mapOf(
                    IMAGE_FILE to MAX_IMAGE_BYTES,
                    TEXT_FILE to MAX_TEXT_BYTES,
                    TOKENIZER_FILE to MAX_TOKENIZER_BYTES,
                ),
            )
            val imageFile = files.getValue(IMAGE_FILE)
            val textFile = files.getValue(TEXT_FILE)
            val tokenizerFile = files.getValue(TOKENIZER_FILE)
            val tokenizerJson = tokenizerFile.readText()
            val sampleTokens = try {
                ClipTokenizer.fromJson(tokenizerJson).encode("a photo")
            } catch (e: Exception) {
                throw IOException("invalid tokenizer.json: ${e.message ?: e.javaClass.simpleName}", e)
            }
            val dim = validateModels(imageFile, textFile, sampleTokens)
            val version = "mobileclip-custom-" + ModelArchive.digest(listOf(imageFile, textFile, tokenizerFile))
            val staging = File(appContext.filesDir, "$CUSTOM_DIR.staging")
            ModelArchive.deleteRecursively(staging)
            if (!staging.mkdirs()) throw IOException("cannot create model staging folder")
            try {
                ModelArchive.copyFile(imageFile, File(staging, IMAGE_FILE))
                ModelArchive.copyFile(textFile, File(staging, TEXT_FILE))
                ModelArchive.copyFile(tokenizerFile, File(staging, TOKENIZER_FILE))
                File(staging, LABEL_FILE).writeText(label)
                File(staging, VERSION_FILE).writeText(version)
                File(staging, DIM_FILE).writeText(dim.toString())
                File(staging, INPUT_FILE).writeText(BUNDLED_INPUT.toString())
                storeLock.write {
                    ModelArchive.swapDirectory(
                        staging = staging,
                        target = customDir(appContext),
                        backup = File(appContext.filesDir, "$CUSTOM_DIR.old"),
                    )
                    generationCounter.incrementAndGet()
                }
            } finally {
                ModelArchive.deleteRecursively(staging)
            }
            return activeInfo(appContext) ?: throw IOException("imported model unavailable")
        } finally {
            ModelArchive.deleteRecursively(work)
        }
    }

    fun loadImageBytes(context: Context): ByteArray? = loadImageSnapshot(context)?.bytes

    fun loadTextBytes(context: Context): ByteArray? = loadTextSnapshot(context)?.textBytes

    fun loadTokenizerJson(context: Context): String? = loadTextSnapshot(context)?.tokenizerJson

    /** Remove the custom bundle so the bundled MobileCLIP-S0 model is used again. */
    fun reset(context: Context) {
        val appContext = context.applicationContext
        storeLock.write {
            ModelArchive.deleteRecursively(customDir(appContext))
            ModelArchive.deleteRecursively(File(appContext.filesDir, "$CUSTOM_DIR.staging"))
            ModelArchive.deleteRecursively(File(appContext.filesDir, "$CUSTOM_DIR.old"))
            generationCounter.incrementAndGet()
        }
    }

    private fun customInfo(context: Context): ClipModelInfo? {
        val dir = customDir(context)
        val image = File(dir, IMAGE_FILE)
        val text = File(dir, TEXT_FILE)
        val tokenizer = File(dir, TOKENIZER_FILE)
        if (!image.isFile || !text.isFile || !tokenizer.isFile) return null
        if (image.length() <= 0 || text.length() <= 0 || tokenizer.length() <= 0) return null
        val version = runCatching { File(dir, VERSION_FILE).readText().trim() }
            .getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val label = runCatching { File(dir, LABEL_FILE).readText().trim() }
            .getOrNull()?.takeIf { it.isNotEmpty() } ?: "Custom model"
        val dim = runCatching { File(dir, DIM_FILE).readText().trim().toInt() }
            .getOrNull()?.takeIf { it > 0 } ?: return null
        val input = runCatching { File(dir, INPUT_FILE).readText().trim().toInt() }
            .getOrNull()?.takeIf { it > 0 } ?: BUNDLED_INPUT
        return ClipModelInfo(
            custom = true,
            label = label,
            version = version,
            dim = dim,
            inputSize = input,
            imageBytes = image.length(),
            textBytes = text.length(),
            tokenizerBytes = tokenizer.length(),
        )
    }

    private fun customDir(context: Context): File = File(context.filesDir, CUSTOM_DIR)

    /** Creates sessions once to verify the ONNX graph contract; returns the joint dimension. */
    private fun validateModels(imageFile: File, textFile: File, sampleTokens: LongArray): Int {
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
        }
        var imageSession: OrtSession? = null
        var textSession: OrtSession? = null
        try {
            imageSession = env.createSession(imageFile.absolutePath, options)
            textSession = env.createSession(textFile.absolutePath, options)
            if (imageSession.inputInfo.size != 1) {
                throw IOException("image model must accept exactly 1 input (got ${imageSession.inputInfo.size})")
            }
            if (textSession.inputInfo.size != 1) {
                throw IOException("text model must accept exactly 1 input (got ${textSession.inputInfo.size})")
            }
            val imageInput = imageSession.inputInfo.values.firstOrNull()?.info as? TensorInfo
                ?: throw IOException("image model has no tensor input")
            if (imageInput.type != OnnxJavaType.FLOAT) {
                throw IOException("image model input must be float32, got ${imageInput.type}")
            }
            val imageShape = imageInput.shape
            if (imageShape.size != 4 || imageShape[1] != 3L || (imageShape[0] > 0L && imageShape[0] != 1L)) {
                throw IOException(
                    "image model input must be 1x3x${BUNDLED_INPUT}x${BUNDLED_INPUT} NCHW",
                )
            }
            if (imageShape[2] > 0 && imageShape[2] != BUNDLED_INPUT.toLong() ||
                imageShape[3] > 0 && imageShape[3] != BUNDLED_INPUT.toLong()
            ) {
                throw IOException(
                    "image model input must be ${BUNDLED_INPUT}x${BUNDLED_INPUT} " +
                        "(got ${imageShape[2]}x${imageShape[3]})",
                )
            }
            val imageDim = staticOutputDim(imageSession, "image model")

            val textInput = textSession.inputInfo.values.firstOrNull()?.info as? TensorInfo
                ?: throw IOException("text model has no tensor input")
            if (textInput.type != OnnxJavaType.INT64) {
                throw IOException("text model input must be int64 token ids, got ${textInput.type}")
            }
            if (textInput.shape.size != 2) {
                throw IOException("text model input must be rank 2 [batch, tokens]")
            }
            if (textInput.shape[0] > 0L && textInput.shape[0] != 1L) {
                throw IOException("text model batch dimension must be 1 or dynamic (got ${textInput.shape[0]})")
            }
            val textTokens = textInput.shape[1]
            if (textTokens > 0L && textTokens != ClipTokenizer.CONTEXT_LENGTH.toLong()) {
                throw IOException(
                    "text model input must accept ${ClipTokenizer.CONTEXT_LENGTH} tokens (got $textTokens)",
                )
            }
            val textDim = staticOutputDim(textSession, "text model")
            if (imageDim != textDim) {
                throw IOException("tower dimensions differ: image=$imageDim text=$textDim")
            }
            if (imageDim !in MIN_DIM..MAX_DIM) {
                throw IOException("embedding dimension $imageDim is outside $MIN_DIM..$MAX_DIM")
            }
            // Execute real smoke probes to reject graphs needing extra inputs or failing at runtime.
            val imgInputName = imageSession.inputNames.first()
            val probeImg = FloatArray(3 * BUNDLED_INPUT * BUNDLED_INPUT) { 0.5f }
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(probeImg),
                longArrayOf(1L, 3L, BUNDLED_INPUT.toLong(), BUNDLED_INPUT.toLong()),
            ).use { tensor ->
                imageSession.run(mapOf(imgInputName to tensor)).use { result ->
                    val out = extractProbeVector(result, "image model")
                    if (out.size != imageDim || !out.all { it.isFinite() }) {
                        throw IOException("image model probe returned invalid output (len=${out.size})")
                    }
                }
            }
            val txtInputName = textSession.inputNames.first()
            OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(sampleTokens),
                longArrayOf(1L, sampleTokens.size.toLong()),
            ).use { tensor ->
                textSession.run(mapOf(txtInputName to tensor)).use { result ->
                    val out = extractProbeVector(result, "text model")
                    if (out.size != textDim || !out.all { it.isFinite() }) {
                        throw IOException("text model probe returned invalid output (len=${out.size})")
                    }
                }
            }
            return imageDim
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("invalid ONNX model: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            runCatching { imageSession?.close() }
            runCatching { textSession?.close() }
            runCatching { options.close() }
        }
    }

    private fun staticOutputDim(session: OrtSession, name: String): Int {
        val output = session.outputInfo.values.firstOrNull()?.info as? TensorInfo
            ?: throw IOException("$name has no tensor output")
        if (output.type != OnnxJavaType.FLOAT) {
            throw IOException("$name output must be float32, got ${output.type}")
        }
        val last = output.shape.lastOrNull() ?: -1L
        if (last <= 0L) throw IOException("$name output dimension must be static")
        return last.toInt()
    }

    private fun extractProbeVector(result: OrtSession.Result, name: String): FloatArray {
        val raw = result[0].value
        return when (raw) {
            is Array<*> -> (raw.firstOrNull() as? FloatArray)
                ?: throw IOException("$name probe returned unexpected 2D output")
            is FloatArray -> raw
            else -> throw IOException("$name probe returned unsupported output type")
        }
    }

    private const val MIN_DIM = 64
    private const val MAX_DIM = 2048
}
