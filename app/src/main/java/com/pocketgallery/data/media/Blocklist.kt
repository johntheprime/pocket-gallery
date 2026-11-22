package com.pocketgallery.data.media

/**
 * Folder blocklist matching (Settings-driven, phase 1).
 *
 * Accepted entry shapes (both compared case-insensitively, leading/trailing
 * slashes ignored):
 * - `Screenshots` — folder NAME: blocks any path containing that segment.
 * - `Pictures/Private` — relative PATH: blocks that folder and everything under it.
 */
object Blocklist {

    /** Marker Android uses to hide a folder from gallery apps and MediaStore scans. */
    const val NOMEDIA_MARKER = ".nomedia"

    fun isHidden(relativePath: String): Boolean =
        relativePath.contains(NOMEDIA_MARKER, ignoreCase = true)

    fun normalize(entry: String): String =
        entry.trim().trim('/').replace('\\', '/').trimEnd('/')

    fun isBlocked(relativePath: String, entries: Set<String>): Boolean {
        if (entries.isEmpty() || relativePath.isBlank()) return false
        val path = relativePath.trim('/').lowercase()
        if (path.isEmpty()) return false
        for (raw in entries) {
            val entry = normalize(raw).lowercase()
            if (entry.isEmpty()) continue
            if (entry.contains('/')) {
                if (path == entry || path.startsWith("$entry/")) return true
            } else {
                if (path.split('/').contains(entry)) return true
            }
        }
        return false
    }
}
