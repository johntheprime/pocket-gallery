package com.pocketgallery.data.ocr

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipInputStream

/** Active PaddleOCR model source shown in Settings and stored in engine versions. */
data class PaddleModelInfo(
    val custom: Boolean,
    val label: String,
    /** Version token persisted on OCR rows, e.g. "paddleocr-v6-tiny". */
    val version: String,
    val detBytes: Long,
    val recBytes: Long,
    val dictBytes: Long,
    val dictLines: Int,
)

/** Loaded model bytes for one engine session. */
class PaddleModelBundle(
    val det: ByteArray,
    val rec: ByteArray,
    val dictionary: List<String>,
)

/**
 * Bundled PaddleOCR models live under `assets/paddleocr/` (det.onnx, rec.onnx, dict.txt); user-imported
 * models are validated ONNX files stored under `filesDir/paddleocr_custom/`.
 * Only a complete, validated model set swaps in — a failed import leaves the
 * previous model (custom or bundled) untouched.
 */
object PaddleModelStore {

    const val ASSET_DIR = "paddleocr"
    const val CUSTOM_DIR = "paddleocr_custom"

    const val DET_FILE = "det.onnx"
    const val REC_FILE = "rec.onnx"
    const val DICT_FILE = "dict.txt"
    private const val LABEL_FILE = "label.txt"
    private const val VERSION_FILE = "version.txt"

    const val BUNDLED_LABEL = "PP-OCRv6 tiny"
    const val BUNDLED_VERSION = "paddleocr-v6-tiny"

    private const val MAX_ZIP_BYTES = 280L * 1024 * 1024
    private const val MAX_DET_BYTES = 128L * 1024 * 1024
    private const val MAX_REC_BYTES = 128L * 1024 * 1024
    private const val MAX_DICT_BYTES = 4L * 1024 * 1024

    fun activeInfo(context: Context): PaddleModelInfo {
        val appContext = context.applicationContext
        val dir = customDir(appContext)
        if (isCompleteCustom(dir)) {
            val label = runCatching {
                File(dir, LABEL_FILE).readText().trim()
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: "Custom model"
            val version = runCatching {
                File(dir, VERSION_FILE).readText().trim()
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: "custom"
            val dictFile = File(dir, DICT_FILE)
            val dictLines = runCatching {
                parsePaddleDictionary(dictFile.readBytes()).size
            }.getOrDefault(0)
            return PaddleModelInfo(
                custom = true,
                label = label,
                version = "paddleocr-$version",
                detBytes = File(dir, DET_FILE).length(),
                recBytes = File(dir, REC_FILE).length(),
                dictBytes = dictFile.length(),
                dictLines = dictLines,
            )
        }
        val sizes = bundledSizes(appContext)
        val dictLines = 6904
        return PaddleModelInfo(
            custom = false,
            label = BUNDLED_LABEL,
            version = BUNDLED_VERSION,
            detBytes = sizes[0],
            recBytes = sizes[1],
            dictBytes = sizes[2],
            dictLines = dictLines,
        )
    }

    fun loadBundle(context: Context): PaddleModelBundle {
        val appContext = context.applicationContext
        val dir = customDir(appContext)
        if (isCompleteCustom(dir)) {
            val det = File(dir, DET_FILE).readBytes()
            val rec = File(dir, REC_FILE).readBytes()
            val dict = parsePaddleDictionary(File(dir, DICT_FILE).readBytes())
            return PaddleModelBundle(det, rec, dict)
        }
        val assets = appContext.assets
        val det = assets.open("$ASSET_DIR/$DET_FILE").use { it.readBytes() }
        val rec = assets.open("$ASSET_DIR/$REC_FILE").use { it.readBytes() }
        val dict = parsePaddleDictionary(
            assets.open("$ASSET_DIR/$DICT_FILE").use { it.readBytes() },
        )
        return PaddleModelBundle(det, rec, dict)
    }

    fun isUsingCustomModel(context: Context): Boolean =
        isCompleteCustom(customDir(context.applicationContext))

    /**
     * Validate a user-selected `.zip` containing `det.onnx`, `rec.onnx` and
     * `dict.txt` (either at the archive root or in a single folder), then
     * atomically replace the active custom model.
     */
    fun importZip(context: Context, uri: Uri): PaddleModelInfo {
        val appContext = context.applicationContext
        val label = displayName(appContext, uri).removeSuffix(".zip").trim().ifEmpty { "Custom model" }
        val tmp = File(appContext.cacheDir, "paddle_import_${System.nanoTime()}")
        if (!tmp.mkdirs()) throw IOException("cannot create import workspace")
        try {
            val zipFile = File(tmp, "model.zip")
            copyUri(appContext, uri, zipFile)
            val det = File(tmp, DET_FILE)
            val rec = File(tmp, REC_FILE)
            val dict = File(tmp, DICT_FILE)
            extractRequired(zipFile, mapOf(
                DET_FILE to det,
                REC_FILE to rec,
                DICT_FILE to dict,
            ))
            if (!det.isFile || !rec.isFile || !dict.isFile) {
                throw IOException("zip must contain det.onnx, rec.onnx and dict.txt")
            }
            val dictionary = try {
                parsePaddleDictionary(dict.readBytes())
            } catch (e: IllegalArgumentException) {
                throw IOException("invalid dict.txt: ${e.message}", e)
            }
            validateModels(det, rec, dictionary)

            val staging = File(appContext.filesDir, "$CUSTOM_DIR.tmp")
            deleteRecursively(staging)
            if (!staging.mkdirs()) throw IOException("cannot create model staging folder")
            try {
                copyFile(det, File(staging, DET_FILE))
                copyFile(rec, File(staging, REC_FILE))
                copyFile(dict, File(staging, DICT_FILE))
                File(staging, LABEL_FILE).writeText(label.take(60))
                val version = "custom-" + java.lang.Long.toString(System.currentTimeMillis(), 16)
                File(staging, VERSION_FILE).writeText(version)
                val target = customDir(appContext)
                val old = File(appContext.filesDir, "$CUSTOM_DIR.old")
                deleteRecursively(old)
                val hadOld = target.exists()
                if (hadOld && !target.renameTo(old)) {
                    throw IOException("cannot replace existing custom model")
                }
                if (!staging.renameTo(target)) {
                    if (hadOld) old.renameTo(target)
                    throw IOException("cannot install custom model")
                }
                deleteRecursively(old)
                PaddleOcrEngine.clearSessionPool()
            } finally {
                deleteRecursively(staging)
            }
            return activeInfo(appContext)
        } finally {
            deleteRecursively(tmp)
        }
    }

    /** Remove the custom model so the bundled PP-OCRv6 model is used again. */
    fun reset(context: Context) {
        val appContext = context.applicationContext
        deleteRecursively(customDir(appContext))
        deleteRecursively(File(appContext.filesDir, "$CUSTOM_DIR.tmp"))
        deleteRecursively(File(appContext.filesDir, "$CUSTOM_DIR.old"))
        PaddleOcrEngine.clearSessionPool()
    }

    private fun customDir(context: Context): File =
        File(context.filesDir, CUSTOM_DIR)

    private fun isCompleteCustom(dir: File): Boolean =
        File(dir, DET_FILE).isFile &&
            File(dir, REC_FILE).isFile &&
            File(dir, DICT_FILE).isFile &&
            File(dir, DET_FILE).length() > 0 &&
            File(dir, REC_FILE).length() > 0 &&
            File(dir, DICT_FILE).length() > 0

    private fun bundledSizes(context: Context): LongArray = runCatching {
        java.util.zip.ZipFile(context.packageCodePath).use { zip ->
            LongArray(3) { index ->
                val name = when (index) {
                    0 -> DET_FILE
                    1 -> REC_FILE
                    else -> DICT_FILE
                }
                zip.getEntry("assets/$ASSET_DIR/$name")?.size ?: 0L
            }
        }
    }.getOrDefault(LongArray(3))

    private fun displayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
        return queried
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "custom-model.zip"
    }

    private fun copyUri(context: Context, uri: Uri, dest: File) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("cannot open selected file")
        input.use { stream ->
            FileOutputStream(dest).use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_ZIP_BYTES) throw IOException("zip file is too large")
                    output.write(buffer, 0, read)
                }
                if (total == 0L) throw IOException("selected file is empty")
            }
        }
    }

    private fun extractRequired(zipFile: File, targets: Map<String, File>) {
        val limits = mapOf(
            DET_FILE to MAX_DET_BYTES,
            REC_FILE to MAX_REC_BYTES,
            DICT_FILE to MAX_DICT_BYTES,
        )
        val extracted = HashSet<String>()
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val base = entry.name.replace('\\', '/').substringAfterLast('/').lowercase(Locale.ROOT)
                    val target = targets[base]
                    if (target != null) {
                        if (!extracted.add(base)) {
                            throw IOException("zip contains duplicate $base")
                        }
                        val limit = limits[base] ?: MAX_DICT_BYTES
                        if (entry.size > limit) throw IOException("$base is too large")
                        writeLimited(zip, target, limit, base)
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun writeLimited(input: ZipInputStream, dest: File, limit: Long, name: String) {
        FileOutputStream(dest).use { output ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) throw IOException("$name is too large")
                output.write(buffer, 0, read)
            }
            if (total == 0L) throw IOException("$name is empty")
        }
    }

    private fun validateModels(detFile: File, recFile: File, dictionary: List<String>) {
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(1)
            setInterOpNumThreads(1)
        }
        var detSession: OrtSession? = null
        var recSession: OrtSession? = null
        try {
            detSession = env.createSession(detFile.absolutePath, options)
            recSession = env.createSession(recFile.absolutePath, options)
            if (detSession.inputNames.isEmpty() || detSession.outputNames.isEmpty()) {
                throw IOException("detection model has no inputs or outputs")
            }
            if (recSession.inputNames.isEmpty() || recSession.outputNames.isEmpty()) {
                throw IOException("recognition model has no inputs or outputs")
            }
            val recInputShape = (recSession.inputInfo.values.firstOrNull()?.info as? TensorInfo)?.shape
            val recHeight = recInputShape?.getOrNull(2) ?: -1L
            if (recHeight > 0 && (recHeight < 16 || recHeight > 128)) {
                throw IOException("recognition model input height is $recHeight; expected 16..128")
            }
            val recOutputInfos =
                recSession.outputInfo.values.mapNotNull { it.info as? TensorInfo }
            val argmaxHead = recOutputInfos.size == 2 && recOutputInfos.all { it.shape?.size == 2 }
            if (!argmaxHead) {
                val recOutputShape = recOutputInfos.firstOrNull()?.shape
                val classes = recOutputShape?.lastOrNull() ?: -1L
                if (classes > 0 && classes != dictionary.size + 2L) {
                    throw IOException(
                        "dictionary has ${dictionary.size} entries but recognition model expects " +
                            "${classes - 2} (blank + space add 2 classes)",
                    )
                }
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("invalid ONNX model: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            runCatching { detSession?.close() }
            runCatching { recSession?.close() }
            runCatching { options.close() }
        }
    }

    private fun copyFile(source: File, dest: File) {
        FileInputStream(source).use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
    }

    private fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) {
            file.listFiles()?.forEach { deleteRecursively(it) }
        }
        file.delete()
    }
}
