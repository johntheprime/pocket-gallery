package com.pocketgallery.data.detection

import android.content.Context
import android.net.Uri
import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.pocketgallery.data.models.ModelArchive
import java.io.File
import java.io.IOException
import java.util.Locale

/** Active YOLO model shown in Settings and stored with detections. */
data class YoloModelInfo(
    val label: String,
    val version: String,
    val labelsCount: Int,
    val inputWidth: Int,
    val inputHeight: Int,
    val modelBytes: Long,
    val labelsBytes: Long,
)

class YoloModelBundle(
    val info: YoloModelInfo,
    val modelBytes: ByteArray,
    val labels: List<String>,
)

/**
 * Optional user-imported YOLO detector. No detector is bundled in the APK
 * (keeps the download small); an Advanced Settings import installs a validated
 * `yolo.onnx` + `labels.txt` bundle under `filesDir/yolo_model/`.
 *
 * Supported graph contracts:
 * - input: float32 NCHW `1x3xHxW` (static or dynamic; 640 when dynamic), RGB 0..1
 * - output: float32 rank-3 detection tensor, either row-per-anchor
 *   (`1xNx(4+classes)` / `1xNx(5+classes)`) or channel-major
 *   (`1x(4+classes)xN`), covering YOLOv8/YOLO11 and YOLOv5-style exports.
 *
 * Validation and swap mirror [com.pocketgallery.data.embedding.ClipModelStore]:
 * a failed import leaves the active model untouched.
 */
object YoloModelStore {

    const val CUSTOM_DIR = "yolo_model"
    const val MODEL_FILE = "yolo.onnx"
    const val LABELS_FILE = "labels.txt"
    private const val LABEL_FILE = "label.txt"
    private const val VERSION_FILE = "version.txt"
    private const val INPUT_FILE = "input.txt"

    private const val MAX_MODEL_BYTES = 256L * 1024 * 1024
    private const val MAX_LABELS_BYTES = 256L * 1024
    private const val DEFAULT_INPUT = 640

    /** Active imported YOLO model, or null when none is installed. */
    fun activeInfo(context: Context): YoloModelInfo? = customInfo(context.applicationContext)

    fun loadBundle(context: Context): YoloModelBundle? {
        val info = activeInfo(context) ?: return null
        val dir = customDir(context.applicationContext)
        return YoloModelBundle(
            info = info,
            modelBytes = File(dir, MODEL_FILE).readBytes(),
            labels = parseLabels(File(dir, LABELS_FILE).readText()),
        )
    }

    fun importZip(context: Context, uri: Uri): YoloModelInfo {
        val appContext = context.applicationContext
        val label = ModelArchive.displayLabel(appContext, uri).take(60)
        val work = File(appContext.cacheDir, "yolo_import_${System.nanoTime()}")
        try {
            val files = ModelArchive.extract(
                context = appContext,
                uri = uri,
                workDir = work,
                limits = mapOf(
                    MODEL_FILE to MAX_MODEL_BYTES,
                    LABELS_FILE to MAX_LABELS_BYTES,
                ),
                aliases = mapOf(
                    "best.onnx" to MODEL_FILE,
                    "classes.txt" to LABELS_FILE,
                ),
            )
            val modelFile = files.getValue(MODEL_FILE)
            val labelsFile = files.getValue(LABELS_FILE)
            val labels = try {
                parseLabels(labelsFile.readText())
            } catch (e: IllegalArgumentException) {
                throw IOException("invalid labels.txt: ${e.message}", e)
            }
            val input = validateModel(modelFile, labels.size)
            val version = "yolo-custom-" + ModelArchive.digest(listOf(modelFile, labelsFile))
            val staging = File(appContext.filesDir, "$CUSTOM_DIR.staging")
            ModelArchive.deleteRecursively(staging)
            if (!staging.mkdirs()) throw IOException("cannot create model staging folder")
            try {
                ModelArchive.copyFile(modelFile, File(staging, MODEL_FILE))
                ModelArchive.copyFile(labelsFile, File(staging, LABELS_FILE))
                File(staging, LABEL_FILE).writeText(label)
                File(staging, VERSION_FILE).writeText(version)
                File(staging, INPUT_FILE).writeText("${input.first}x${input.second}")
                ModelArchive.swapDirectory(
                    staging = staging,
                    target = customDir(appContext),
                    backup = File(appContext.filesDir, "$CUSTOM_DIR.old"),
                )
            } finally {
                ModelArchive.deleteRecursively(staging)
            }
            return activeInfo(appContext) ?: throw IOException("imported model unavailable")
        } finally {
            ModelArchive.deleteRecursively(work)
        }
    }

    /** Remove the imported detector and all stored detections. */
    fun reset(context: Context) {
        val appContext = context.applicationContext
        ModelArchive.deleteRecursively(customDir(appContext))
        ModelArchive.deleteRecursively(File(appContext.filesDir, "$CUSTOM_DIR.staging"))
        ModelArchive.deleteRecursively(File(appContext.filesDir, "$CUSTOM_DIR.old"))
    }

    /** One class name per line; blank lines ignored; bounds keep DB/query sane. */
    fun parseLabels(text: String): List<String> {
        val labels = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.take(64).lowercase(Locale.ROOT) }
            .toList()
        if (labels.isEmpty()) throw IllegalArgumentException("at least one class label is required")
        if (labels.size > 2048) throw IllegalArgumentException("too many class labels (${labels.size})")
        if (labels.toSet().size != labels.size) throw IllegalArgumentException("duplicate class labels")
        return labels
    }

    private fun customInfo(context: Context): YoloModelInfo? {
        val dir = customDir(context)
        val model = File(dir, MODEL_FILE)
        val labels = File(dir, LABELS_FILE)
        if (!model.isFile || !labels.isFile || model.length() <= 0 || labels.length() <= 0) return null
        val version = runCatching { File(dir, VERSION_FILE).readText().trim() }
            .getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val label = runCatching { File(dir, LABEL_FILE).readText().trim() }
            .getOrNull()?.takeIf { it.isNotEmpty() } ?: "Custom YOLO model"
        val parsedLabels = runCatching { parseLabels(labels.readText()) }.getOrNull() ?: return null
        val input = runCatching {
            val parts = File(dir, INPUT_FILE).readText().trim().split("x")
            parts[0].toInt() to parts[1].toInt()
        }.getOrNull()?.takeIf { it.first > 0 && it.second > 0 } ?: return null
        return YoloModelInfo(
            label = label,
            version = version,
            labelsCount = parsedLabels.size,
            inputWidth = input.first,
            inputHeight = input.second,
            modelBytes = model.length(),
            labelsBytes = labels.length(),
        )
    }

    private fun customDir(context: Context): File = File(context.filesDir, CUSTOM_DIR)

    /** Returns the model input size (width to height). */
    private fun validateModel(modelFile: File, classes: Int): Pair<Int, Int> {
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT)
        }
        var session: OrtSession? = null
        try {
            session = env.createSession(modelFile.absolutePath, options)
            val input = session.inputInfo.values.firstOrNull()?.info as? TensorInfo
                ?: throw IOException("model has no tensor input")
            if (input.type != OnnxJavaType.FLOAT) {
                throw IOException("model input must be float32, got ${input.type}")
            }
            val inShape = input.shape
            if (inShape.size != 4 || inShape[1] != 3L) {
                throw IOException("model input must be NCHW 1x3xHxW")
            }
            val width = if (inShape[3] > 0) inShape[3].toInt() else DEFAULT_INPUT
            val height = if (inShape[2] > 0) inShape[2].toInt() else DEFAULT_INPUT
            if (width !in 32..1280 || height !in 32..1280 || width % 32 != 0 || height % 32 != 0) {
                throw IOException("unsupported model input size ${width}x$height (multiples of 32 up to 1280)")
            }
            val output = session.outputInfo.values.firstOrNull()?.info as? TensorInfo
                ?: throw IOException("model has no tensor output")
            if (output.type != OnnxJavaType.FLOAT) {
                throw IOException("model output must be float32, got ${output.type}")
            }
            val outShape = output.shape
            if (outShape.size != 3) {
                throw IOException("model output must be rank 3 (e.g. 1x84x8400), got ${outShape.joinToString("x")}")
            }
            val a = outShape[1]
            val b = outShape[2]
            if (a <= 0 || b <= 0) {
                throw IOException("model output dimensions must be static")
            }
            val rowPerAnchor = b == 4L + classes || b == 5L + classes
            val channelMajor = a == 4L + classes || a == 5L + classes
            if (!rowPerAnchor && !channelMajor) {
                throw IOException(
                    "output ${outShape.joinToString("x")} does not match $classes labels " +
                        "(expected 4+classes or 5+classes on one axis)",
                )
            }
            return width to height
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("invalid ONNX model: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            runCatching { session?.close() }
            runCatching { options.close() }
        }
    }
}
