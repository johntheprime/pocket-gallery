package com.pocketgallery.data.media

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

/**
 * Reconciles MediaStore itself with the filesystem before Room is reconciled
 * against MediaStore.
 *
 * Files replaced, renamed or copied via MTP / file managers / shell scripts can
 * leave MediaStore holding rows for files that no longer exist while the new
 * files on disk are never scanned. A MediaStore-only sync then agrees with Room
 * and reports "up to date" while every indexed thumbnail fails to open.
 *
 * Instead of walking all of shared storage (too slow on FUSE), we check the
 * directories MediaStore already indexes plus immediate subfolders of `DCIM/`
 * and `Pictures/`, list each directory once, ask MediaScanner to index the
 * unscanned files, and delete ghost MediaStore rows whose files are gone.
 * Returns the set of ghost MediaStore ids removed (or to ignore) this pass.
 */
internal class MediaStoreReconciler(private val context: Context) {

    suspend fun repairMediaStore(
        store: List<StoreMeta>,
        isHiddenPath: (String) -> Boolean,
    ): Set<Long> = withContext(Dispatchers.IO) {
        val rootDir = Environment.getExternalStorageDirectory()
        val candidates = LinkedHashSet<String>()
        for (row in store) {
            if (row.relativePath.isNotBlank()) candidates.add(normalizeDir(row.relativePath))
        }
        for (base in listOf("DCIM", "Pictures")) {
            val baseDir = File(rootDir, base)
            val subs = baseDir.listFiles { f -> f.isDirectory && !f.name.startsWith('.') }
            for (sub in subs.orEmpty()) candidates.add("$base/${sub.name}/")
        }

        val diskByDir = HashMap<String, Set<String>>()
        for (dir in candidates) {
            if (isHiddenPath(dir) || hasHiddenSegment(dir)) continue
            val dirFile = File(rootDir, dir)
            val names = dirFile.list() ?: continue // null = unreadable: never treat as empty
            if (File(dirFile, Blocklist.NOMEDIA_MARKER).exists()) continue
            diskByDir[dir] = names.filterTo(HashSet()) { isImageFileName(it) }
        }

        val drift = findMediaDrift(store, diskByDir) { rel ->
            File(rootDir, rel).isFile
        }

        if (drift.unscanned.isNotEmpty()) {
            scanPaths(drift.unscanned.map { File(rootDir, it).absolutePath })
        }
        if (drift.ghostIds.isNotEmpty()) {
            deleteGhostRows(drift.ghostIds)
        }
        Log.i(TAG, "MediaStore drift repair: scanned=${drift.unscanned.size}, ghosts=${drift.ghostIds.size}")
        drift.ghostIds.toSet()
    }

    private suspend fun scanPaths(absolutePaths: List<String>) {
        for (chunk in absolutePaths.chunked(SCAN_CHUNK)) {
            withTimeoutOrNull(SCAN_TIMEOUT_MS) {
                suspendCancellableCoroutine<Unit> { cont ->
                    val remaining = AtomicInteger(chunk.size)
                    try {
                        MediaScannerConnection.scanFile(
                            context,
                            chunk.toTypedArray(),
                            null,
                        ) { _, _ ->
                            if (remaining.decrementAndGet() == 0 && cont.isActive) {
                                cont.resume(Unit)
                            }
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "Media scan failed for chunk of ${chunk.size}", t)
                        if (cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
    }

    private fun deleteGhostRows(ids: List<Long>) {
        val storeUri = MediaStoreRow.filesCollection()
        for (chunk in ids.chunked(SQL_DELETE_CHUNK)) {
            runCatching {
                val placeholders = chunk.joinToString(",") { "?" }
                context.contentResolver.delete(
                    storeUri,
                    "_id IN ($placeholders)",
                    chunk.map { it.toString() }.toTypedArray(),
                )
            }
        }
    }

    private fun normalizeDir(relativePath: String): String =
        relativePath.trim('/').let { if (it.isEmpty()) "" else "$it/" }

    private fun hasHiddenSegment(dir: String): Boolean =
        dir.trim('/').split('/').any { it.isEmpty() || it.startsWith('.') }

    companion object {
        private const val TAG = "MediaStoreReconciler"
        private const val SCAN_CHUNK = 120
        private const val SCAN_TIMEOUT_MS = 30_000L
        private const val SQL_DELETE_CHUNK = 900
    }
}
