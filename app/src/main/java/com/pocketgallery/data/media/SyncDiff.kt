package com.pocketgallery.data.media

import kotlin.math.abs

/**
 * Lightweight MediaStore row used by the full reconciliation pass. Gallery
 * renames and moves keep `_ID` and `DATE_MODIFIED` unchanged, and MediaStore
 * may insert rows whose `DATE_MODIFIED` predates the last sync's checkpoint,
 * so the indexer compares these fields for every image instead of trusting a
 * high-water mark.
 */
data class StoreMeta(
    val id: Long,
    val relativePath: String,
    val displayName: String,
    val dateModifiedMs: Long,
    val sizeBytes: Long,
)

/** Lightweight indexed row (subset of `photos`) compared against [StoreMeta]. */
data class IndexedMeta(
    val id: Long,
    val relativePath: String,
    val displayName: String,
    val dateModifiedMs: Long,
    val sizeBytes: Long,
    /** Compressed rows tolerate a 1 s DATE_MODIFIED skew (see normalizedFresh). */
    val compressed: Boolean = false,
    val isVideo: Boolean = false,
)

/** What one sync pass must do after comparing MediaStore with Room. */
data class SyncPlan(
    /** New or changed rows whose full MediaStore row must be fetched and merged. */
    val toFetch: List<Long>,
    /** Indexed rows that disappeared, became videos, or now live in a hidden folder. */
    val toDelete: List<Long>,
    /** Image rows skipped because their folder is blocklisted or `.nomedia`. */
    val blocked: Int,
)

/**
 * Reconciles every indexed row against every image row in MediaStore.
 *
 * - A visible store row is fetched when its id is new, when the indexed row is
 *   a legacy video, or when path / display name / size / modified date drifted.
 * - A store row in a blocklisted or `.nomedia` folder is never indexed; an
 *   already indexed row there is removed.
 * - Indexed rows missing from the store are removed when [storeComplete] is
 *   true. When the store query failed, only rows that are videos or whose own
 *   stored path is hidden are removed, so a failed query can never wipe the
 *   index.
 */
fun planSync(
    store: List<StoreMeta>,
    indexed: List<IndexedMeta>,
    storeComplete: Boolean,
    isHiddenPath: (String) -> Boolean,
): SyncPlan {
    val indexedById = indexed.associateBy { it.id }
    val storeIds = HashSet<Long>(store.size * 2)
    val toFetch = ArrayList<Long>()
    val toDelete = ArrayList<Long>()
    val deleted = HashSet<Long>()
    var blocked = 0

    fun delete(id: Long) {
        if (deleted.add(id)) toDelete.add(id)
    }

    for (row in store) {
        storeIds.add(row.id)
        if (isHiddenPath(row.relativePath)) {
            blocked++
            if (row.id in indexedById) delete(row.id)
            continue
        }
        val old = indexedById[row.id]
        if (old == null || old.isVideo || drifted(old, row)) {
            toFetch.add(row.id)
        }
    }

    for (old in indexed) {
        if (old.isVideo) {
            // Videos are no longer part of the index.
            delete(old.id)
        } else if (old.id !in storeIds) {
            if (storeComplete || isHiddenPath(old.relativePath)) delete(old.id)
        }
    }

    return SyncPlan(toFetch = toFetch, toDelete = toDelete, blocked = blocked)
}

/** True when the indexed metadata no longer matches the store row. */
private fun drifted(old: IndexedMeta, row: StoreMeta): Boolean {
    if (old.relativePath != row.relativePath) return true
    if (old.displayName != row.displayName) return true
    if (old.sizeBytes != row.sizeBytes) return true
    if (old.dateModifiedMs == row.dateModifiedMs) return false
    // A compressed photo overwritten in place can show a 1 s DATE_MODIFIED
    // skew while its byte count is unchanged — the same file, not an edit.
    return !(old.compressed && abs(old.dateModifiedMs - row.dateModifiedMs) <= 1_000L)
}
