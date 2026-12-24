package com.pocketgallery.data.ocr

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Opt-in engine #2: MIUI's system Paddle OCR (com.miui.contentextension),
 * invoked through a small root helper (`app_process`) because the models and
 * native libraries live in a system APK. Keeps the app itself fully offline and
 * without extra permissions; requires root and MIUI 14's ContentExtension.
 *
 * Each worker session owns one persistent helper process, started lazily so
 * unused sessions cost nothing. Images are passed as temporary files in the
 * app cache; the helper returns normalized OCR fragments and [MiuiLineBuilder]
 * groups them into visual lines.
 */
class MiuiSystemOcrEngine(private val context: Context) : OcrEngine {

    override val version: String = "miui-paddle-1"

    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null

    override fun newSession(): OcrEngine = MiuiSystemOcrEngine(context)

    override suspend fun recognize(input: OcrInput): OcrResult = withContext(Dispatchers.IO) {
        val temp = copyToTempFile(input.uri)
        try {
            val raw = synchronized(this@MiuiSystemOcrEngine) {
                runRecognition(temp.absolutePath, input.width, input.height)
            }
            OcrResult(MiuiLineBuilder.build(raw))
        } finally {
            temp.delete()
        }
    }

    private fun copyToTempFile(uri: android.net.Uri): File {
        val file = File.createTempFile("miui-ocr-", ".img", context.cacheDir)
        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw IOException("cannot open OCR input URI")
            stream.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        return file
    }

    private fun runRecognition(
        path: String,
        displayWidth: Int,
        displayHeight: Int,
    ): List<MiuiOcrItem> {
        var p = process
        if (p == null || !p.isAlive) {
            destroyLocked()
            startLocked()
        }
        val out = writer ?: throw IOException("MIUI OCR helper is not connected")
        if (reader == null) throw IOException("MIUI OCR helper is not connected")
        out.write("IMG\t")
        out.write(path)
        out.write("\n")
        out.flush()

        val header = readLineWithTimeout(READ_TIMEOUT_MS)
            ?: throw IOException("MIUI OCR helper stopped unexpectedly")
        if (header.startsWith("ERROR\t")) {
            throw IOException("MIUI OCR error: ${decode(header.substringAfter('\t'))}")
        }
        if (!header.startsWith("RESULT\t")) {
            throw IOException("MIUI OCR helper protocol error: $header")
        }
        val headerParts = header.split('\t')
        if (headerParts.size < 4) throw IOException("MIUI OCR malformed result header")
        val width = headerParts[1].toIntOrNull() ?: throw IOException("MIUI OCR bad bitmap width")
        val height = headerParts[2].toIntOrNull() ?: throw IOException("MIUI OCR bad bitmap height")
        val count = headerParts[3].toIntOrNull() ?: throw IOException("MIUI OCR bad item count")
        if (width <= 0 || height <= 0) throw IOException("MIUI OCR empty bitmap dimensions")
        return parseItems(count, displayWidth, displayHeight)
    }

    private fun parseItems(
        count: Int,
        displayWidth: Int,
        displayHeight: Int,
    ): List<MiuiOcrItem> {
        val items = ArrayList<MiuiOcrItem>(count.coerceAtLeast(0))
        while (true) {
            val line = readLineWithTimeout(READ_TIMEOUT_MS)
                ?: throw IOException("MIUI OCR helper stopped mid-result")
            if (line == "END") break
            if (!line.startsWith("ITEM\t")) continue
            val parts = line.split('\t')
            if (parts.size < 8) continue
            val text = decode(parts[1])
            val confidence = parts[2].toFloatOrNull() ?: 0f
            val nx1 = parts[4].toFloatOrNull() ?: continue
            val ny1 = parts[5].toFloatOrNull() ?: continue
            val nx2 = parts[6].toFloatOrNull() ?: continue
            val ny2 = parts[7].toFloatOrNull() ?: continue
            val w = displayWidth.coerceAtLeast(1)
            val h = displayHeight.coerceAtLeast(1)
            val box = OcrBox(
                left = (minOf(nx1, nx2) * w).roundToInt().coerceIn(0, w),
                top = (minOf(ny1, ny2) * h).roundToInt().coerceIn(0, h),
                right = (maxOf(nx1, nx2) * w).roundToInt().coerceIn(0, w),
                bottom = (maxOf(ny1, ny2) * h).roundToInt().coerceIn(0, h),
            )
            items.add(MiuiOcrItem(text, confidence, box))
        }
        return items
    }

    private fun startLocked(): Process = synchronized(START_LOCK) {
        if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) {
            throw IOException("MIUI system OCR requires arm64-v8a")
        }
        val appApk = context.applicationInfo.sourceDir
        val command = buildString {
            append("CLASSPATH='")
            append(shQuote(appApk))
            append("' /system/bin/app_process /data/local/tmp ")
            append("com.pocketgallery.data.ocr.MiuiOcrHelper '")
            append(shQuote(SYSTEM_OCR_APK))
            append("' '")
            append(shQuote(WORK_DIR))
            append("'")
        }
        val log = File(context.cacheDir, "miui_ocr_helper.log")
        val p = try {
            ProcessBuilder("su", "-c", command)
                .redirectError(log)
                .start()
        } catch (e: IOException) {
            throw IOException("cannot start root helper (is root enabled?)", e)
        }
        process = p
        writer = BufferedWriter(OutputStreamWriter(p.outputStream, StandardCharsets.UTF_8))
        reader = BufferedReader(InputStreamReader(p.inputStream, StandardCharsets.UTF_8))
        val ready = readLineWithTimeout(30_000L)
        when {
            ready == null -> {
                destroyLocked()
                throw IOException("MIUI OCR helper did not become ready (root denied or timeout)")
            }
            ready.startsWith("ERROR\t") -> {
                destroyLocked()
                throw IOException("MIUI OCR helper failed to start: ${decode(ready.substringAfter('\t'))}")
            }
        }
        if (ready != "READY") {
            destroyLocked()
            throw IOException("MIUI OCR helper unexpected startup: $ready")
        }
        p
    }

    /**
     * Bounded read of the helper protocol. A hung helper process must never
     * block a worker forever; on timeout the helper is killed so the next
     * photo starts a fresh one.
     */
    private fun readLineWithTimeout(timeoutMs: Long): String? {
        val result = AtomicReference<String?>(null)
        val thread = Thread {
            result.set(runCatching { reader?.readLine() }.getOrNull())
        }
        thread.isDaemon = true
        thread.start()
        thread.join(timeoutMs)
        if (thread.isAlive) {
            destroyLocked()
            return null
        }
        return result.get()
    }

    private fun destroyLocked() {
        runCatching { writer?.close() }
        runCatching { reader?.close() }
        runCatching { process?.destroy() }
        process = null
        writer = null
        reader = null
    }

    override fun close() {
        synchronized(this) {
            if (process != null && process?.isAlive == true) {
                runCatching {
                    writer?.write("QUIT\n")
                    writer?.flush()
                }
            }
            destroyLocked()
        }
    }

    companion object {
        /** Serialize helper startup so parallel workers never race model extraction. */
        private val START_LOCK = Any()

        const val SYSTEM_OCR_APK =
            "/product/priv-app/MIUIContentExtension_S/MIUIContentExtension_S.apk"
        const val WORK_DIR = "/data/local/tmp/pocketgallery_miui_ocr"
        /** Per-line protocol timeout; kills the helper instead of hanging a worker. */
        const val READ_TIMEOUT_MS = 45_000L

        /**
         * MIUI system OCR only exists where MIUI's ContentExtension APK is
         * present at the supported path and the device can run its arm64
         * Paddle libraries. Other phones never see the engine option.
         */
        fun isAvailable(): Boolean {
            val abis = runCatching { Build.SUPPORTED_ABIS }.getOrNull() ?: return false
            return abis.any { it == "arm64-v8a" } && File(SYSTEM_OCR_APK).isFile
        }

        private fun decode(value: String): String =
            String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8)

        private fun shQuote(path: String): String = path.replace("'", "'\\''")
    }
}
