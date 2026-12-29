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
 * Finds unscanned disk files and ghost MediaStore rows only inside directories
 * whose filesystem listing succeeded ([diskImagesByDir]). A directory missing
 * from the map is never treated as empty, so a failed listing can never mass-mark
 * healthy rows as ghosts.
 *
 * A MediaStore row is a ghost only when its file is missing from the listing AND
 * [fileExists] confirms the file is not on disk. Case-only differences count as
 * already indexed so a case-insensitive filesystem never produces duplicates.
 */
fun findMediaDrift(
    store: List<StoreMeta>,
    diskImagesByDir: Map<String, Set<String>>,
    fileExists: (relativePathAndName: String) -> Boolean,
): MediaDrift {
    val storeByDir = store.groupBy { it.relativePath }
    val unscanned = ArrayList<String>()
    val ghostIds = ArrayList<Long>()

    for ((dir, diskNames) in diskImagesByDir) {
        val rows = storeByDir[dir].orEmpty()
        val storeNamesLower = rows.mapTo(HashSet()) { it.displayName.lowercase() }
        for (name in diskNames.sorted()) {
            if (name.lowercase() !in storeNamesLower) {
                unscanned.add(relativeFilePath(dir, name))
            }
        }
        for (row in rows) {
            if (row.displayName in diskNames) continue
            val rel = relativeFilePath(dir, row.displayName)
            if (!fileExists(rel)) ghostIds.add(row.id)
        }
    }

    return MediaDrift(unscanned = unscanned, ghostIds = ghostIds)
}
