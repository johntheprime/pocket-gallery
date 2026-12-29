package com.pocketgallery.data.media

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.SystemClock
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
 * directories MediaStore already indexes (deduplicated case-insensitively for
 * casefolded filesystems) plus immediate subfolders of `DCIM/` and `Pictures/`,
 * list each directory once, ask MediaScanner to index genuinely unscanned
 * files, and delete ghost MediaStore rows whose files are gone.
 * Returns the set of ghost MediaStore ids removed (or to ignore) this pass.
 */
internal class MediaStoreReconciler(private val context: Context) {

    suspend fun repairMediaStore(
        store: List<StoreMeta>,
        isHiddenPath: (String) -> Boolean,
        lastScanAttemptMs: MutableMap<String, Long>,
    ): Set<Long> = withContext(Dispatchers.IO) {
        val rootDir = Environment.getExternalStorageDirectory()
        val candidateByKey = LinkedHashMap<String, String>()
        fun addCandidate(relPath: String) {
            val norm = relPath.trimEnd('/').let { if (it.isEmpty()) "" else "$it/" }
            if (norm.isBlank()) return
            candidateByKey.putIfAbsent(dirGroupKey(norm), norm)
        }
        for (row in store) {
            if (row.relativePath.isNotBlank()) addCandidate(row.relativePath)
        }
        for (base in listOf("DCIM", "Pictures")) {
            val baseDir = File(rootDir, base)
            val subs = baseDir.listFiles { f -> f.isDirectory && !f.name.startsWith('.') }
            for (sub in subs.orEmpty()) addCandidate("$base/${sub.name}/")
        }

        val diskByDir = LinkedHashMap<String, Set<String>>()
        for (dir in candidateByKey.values) {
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
            val now = SystemClock.elapsedRealtime()
            val toScan = selectPathsToScan(
                unscanned = drift.unscanned,
                lastAttemptMs = lastScanAttemptMs,
                nowMs = now,
                cooldownMs = RESCAN_COOLDOWN_MS,
            )
            if (toScan.isNotEmpty()) {
                scanPaths(toScan.map { File(rootDir, it).absolutePath })
            }
        }
        if (drift.ghostIds.isNotEmpty()) {
            deleteGhostRows(drift.ghostIds)
        }
        Log.i(
            TAG,
            "MediaStore drift repair: unscanned=${drift.unscanned.size}, " +
                "ghosts=${drift.ghostIds.size}",
        )
        drift.ghostIds.toSet()
    }

    private suspend fun scanPaths(absolutePaths: List<String>) {
        val startedAt = SystemClock.elapsedRealtime()
        for (chunk in absolutePaths.chunked(SCAN_CHUNK)) {
            if (SystemClock.elapsedRealtime() - startedAt >= SCAN_BUDGET_MS) {
                Log.w(TAG, "Media scan time budget reached; remaining paths deferred to next sync")
                break
            }
            withTimeoutOrNull(SCAN_CHUNK_TIMEOUT_MS) {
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

    private fun hasHiddenSegment(dir: String): Boolean =
        dir.trim('/').split('/').any { it.isEmpty() || it.startsWith('.') }

    companion object {
        private const val TAG = "MediaStoreReconciler"
        private const val SCAN_CHUNK = 100
        private const val SCAN_CHUNK_TIMEOUT_MS = 12_000L
        private const val SCAN_BUDGET_MS = 45_000L
        private const val RESCAN_COOLDOWN_MS = 15 * 60_000L
        private const val SQL_DELETE_CHUNK = 900
    }
}
