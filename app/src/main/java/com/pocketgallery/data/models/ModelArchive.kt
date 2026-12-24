package com.pocketgallery.data.models

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Shared, bounded model-zip handling for the replaceable on-device models
 * (MobileCLIP and YOLO). Extraction is streamed to a temporary folder with
 * per-entry and total size caps; callers validate the extracted files and then
 * swap the staging folder into place atomically so a bad import never damages
 * the active model.
 */
internal object ModelArchive {

    const val MAX_ZIP_BYTES = 420L * 1024 * 1024

    /**
     * Copy [uri] into [workDir], extract the required basenames (matched
     * case-insensitively at any archive depth) into [workDir]/files, and return
     * them keyed by their lowercase target names. Rejects duplicates, missing
     * entries and oversized entries.
     */
    fun extract(
        context: Context,
        uri: Uri,
        workDir: File,
        limits: Map<String, Long>,
        aliases: Map<String, String> = emptyMap(),
    ): Map<String, File> {
        deleteRecursively(workDir)
        if (!workDir.mkdirs()) throw IOException("cannot create import workspace")
        val zipFile = File(workDir, "model.zip")
        copyUri(context, uri, zipFile)
        val outDir = File(workDir, "files")
        if (!outDir.mkdirs()) throw IOException("cannot create extraction folder")
        val targets = limits.keys.associateWith { File(outDir, it) }
        val extracted = HashSet<String>()
        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val entryBase = entry.name.replace('\\', '/').substringAfterLast('/').lowercase(Locale.ROOT)
                    val base = aliases[entryBase] ?: entryBase
                    val target = targets[base]
                    if (target != null) {
                        if (!extracted.add(base)) throw IOException("zip contains duplicate $base")
                        val limit = limits.getValue(base)
                        if (entry.size > limit) throw IOException("$base is too large")
                        writeLimited(zip, target, limit, base)
                    }
                }
                zip.closeEntry()
            }
        }
        val missing = limits.keys.filter { it !in extracted }
        if (missing.isNotEmpty()) {
            throw IOException("zip must contain ${limits.keys.joinToString(", ")}")
        }
        return targets
    }

    /** Display label from the picked document name, minus the `.zip` suffix. */
    fun displayLabel(context: Context, uri: Uri): String {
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
        val name = queried
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "model.zip"
        return name.removeSuffix(".zip").removeSuffix(".ZIP").trim().ifEmpty { "Custom model" }
    }

    fun copyFile(source: File, dest: File) {
        FileInputStream(source).use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
    }

    /**
     * Replace [target] with [staging]. If the rename succeeds the previous
     * directory is removed; on failure the old directory is restored.
     */
    fun swapDirectory(staging: File, target: File, backup: File) {
        backup.parentFile?.mkdirs()
        deleteRecursively(backup)
        val hadOld = target.exists()
        if (hadOld && !target.renameTo(backup)) throw IOException("cannot replace existing model")
        if (!staging.renameTo(target)) {
            if (hadOld) backup.renameTo(target)
            throw IOException("cannot install model")
        }
        deleteRecursively(backup)
    }

    fun deleteRecursively(file: File) {
        if (!file.exists()) return
        if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
        file.delete()
    }

    /** Short SHA-256 over the given files' bytes. */
    fun digest(files: List<File>): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        for (file in files) {
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    md.update(buffer, 0, read)
                }
            }
        }
        return md.digest().take(8).joinToString("") { byte -> "%02x".format(byte) }
    }

    fun assetLength(context: Context, asset: String): Long = runCatching {
        java.util.zip.ZipFile(context.packageCodePath).use { zip ->
            zip.getEntry("assets/$asset")?.size ?: 0L
        }
    }.getOrDefault(0L)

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
}
