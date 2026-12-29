package com.pocketgallery.data.media

/**
 * Difference between MediaStore and the files actually on disk for the
 * directories we checked. Pure data so sync tests can run without Android.
 */
data class MediaDrift(
    /** Relative file paths (`relativePath + name`) on disk missing from MediaStore. */
    val unscanned: List<String>,
    /** MediaStore `_id`s of image rows whose backing file is gone from disk. */
    val ghostIds: List<Long>,
)

internal val IMAGE_EXTENSIONS: Set<String> = setOf(
    "jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "avif", "dng",
)

fun isImageFileName(name: String): Boolean {
    if (name.isBlank() || name.startsWith('.')) return false
    val ext = name.substringAfterLast('.', missingDelimiterValue = "")
        .lowercase()
    return ext in IMAGE_EXTENSIONS
}

/** Join a MediaStore `relativePath` (which may or may not end in `/`) and a file name. */
fun relativeFilePath(relativePath: String, displayName: String): String =
    relativePath.trimEnd('/') + "/" + displayName

/**
 * Case-insensitive directory grouping key (without trailing slash).
 * On casefolded FUSE filesystems `/DCIM/Camera` and `/DCIM/camera` are the same
 * folder (same inode), while MediaStore `RELATIVE_PATH` rows can carry either
 * casing depending on which app inserted them. Grouping by exact string splits
 * one real folder into disjoint subsets that each look like thousands of new
 * files on disk — re-scanning them on every sync forever.
 */
fun dirGroupKey(relativePath: String): String = relativePath.trim().trim('/').lowercase()

/** Normalized relative directory for joining file names (trailing slash). */
private fun dirPrefix(relativePath: String): String =
    relativePath.trimEnd('/') + "/"

/**
 * Finds unscanned disk files and ghost MediaStore rows only inside directories
 * whose filesystem listing succeeded ([diskImagesByDir]). A directory missing
 * from the map is never treated as empty, so a failed listing can never mass-mark
 * healthy rows as ghosts.
 *
 * Both directory matching and filename matching are case-insensitive: directory
 * keys that differ only in case are merged into one group, and case-only
 * filename differences count as already indexed. A MediaStore row is a ghost
 * only when its file is missing from the merged listing AND [fileExists]
 * confirms the file is not on disk.
 */
fun findMediaDrift(
    store: List<StoreMeta>,
    diskImagesByDir: Map<String, Set<String>>,
    fileExists: (relativePathAndName: String) -> Boolean,
): MediaDrift {
    val storeByDir = store.groupBy { dirGroupKey(it.relativePath) }

    // Merge directory listings that differ only in path casing (e.g. DCIM/Camera
    // vs DCIM/camera) so the same inode is never compared against half its rows.
    data class MergedDir(val displayPath: String, val names: LinkedHashSet<String>)

    val mergedDirs = LinkedHashMap<String, MergedDir>()
    for ((dir, names) in diskImagesByDir) {
        val key = dirGroupKey(dir)
        val entry = mergedDirs.getOrPut(key) { MergedDir(dirPrefix(dir), LinkedHashSet()) }
        entry.names.addAll(names)
    }

    val unscanned = ArrayList<String>()
    val ghostIds = LinkedHashSet<Long>()

    for ((key, entry) in mergedDirs) {
        val rows = storeByDir[key].orEmpty()
        val storeNamesLower = rows.mapTo(HashSet()) { it.displayName.lowercase() }
        val diskNamesLower = entry.names.mapTo(HashSet()) { it.lowercase() }

        for (name in entry.names.sorted()) {
            if (name.lowercase() !in storeNamesLower) {
                unscanned.add(entry.displayPath + name)
            }
        }
        for (row in rows) {
            if (row.displayName.lowercase() in diskNamesLower) continue
            val rel = relativeFilePath(row.relativePath, row.displayName)
            if (!fileExists(rel)) ghostIds.add(row.id)
        }
    }

    return MediaDrift(unscanned = unscanned, ghostIds = ghostIds.toList())
}

/**
 * Filters unscanned relative file paths to those not submitted to MediaScanner
 * within [cooldownMs]. Files that MediaScanner rejects (unsupported format,
 * hidden ancestor, corrupt header) would otherwise be re-submitted on every
 * single sync, stalling the syncing flag indefinitely. [lastAttemptMs] keys are
 * case-insensitive ([dirGroupKey]-style lowercase path). Mutates [lastAttemptMs]
 * for the returned paths so concurrent or immediate follow-up syncs skip them.
 */
fun selectPathsToScan(
    unscanned: List<String>,
    lastAttemptMs: MutableMap<String, Long>,
    nowMs: Long,
    cooldownMs: Long,
): List<String> {
    val selected = ArrayList<String>()
    for (rel in unscanned.distinctBy { it.lowercase() }) {
        val key = rel.lowercase()
        val last = lastAttemptMs[key]
        if (last != null && nowMs - last < cooldownMs) continue
        lastAttemptMs[key] = nowMs
        selected.add(rel)
    }
    return selected
}
