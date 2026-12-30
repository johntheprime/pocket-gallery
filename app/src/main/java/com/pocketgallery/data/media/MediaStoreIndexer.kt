package com.pocketgallery.data.media

import android.content.Context
import com.pocketgallery.data.db.PagedIds
import com.pocketgallery.data.db.dao.EmbeddingDao
import com.pocketgallery.data.db.dao.OcrLineDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.SearchDao
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.settings.IndexState
import com.pocketgallery.data.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class SyncResult(
    val inserted: Int,
    val updated: Int,
    val deleted: Int,
    val blocked: Int,
)

/**
 * Compressed photos must not inherit MediaStore's rewritten DATE_TAKEN: an
 * in-place overwrite makes MediaProvider report the write time as the capture
 * date. Keep the pre-compression value (and its baseline) so the grid keeps
 * grouping the photo under the day it was actually taken. Original rows in the
 * originals album keep the date they were published with for the same reason.
 * Uncompressed rows pass through unchanged.
 */
internal fun preserveCompressionMetadata(old: PhotoEntity, fresh: PhotoEntity): PhotoEntity {
    val isBackup = old.backupOfPhotoId != null
    if (old.compressedAtMs == null && !isBackup) return fresh
    val originalDate = old.originalDateTakenMs ?: old.dateTakenMs
    return fresh.copy(
        dateTakenMs = originalDate,
        // A backup is not a compressed photo: it has no compression baseline
        // of its own, only the capture date we published it with.
        originalDateTakenMs = if (isBackup) old.originalDateTakenMs else originalDate,
        compressedAtMs = old.compressedAtMs,
        originalSizeBytes = old.originalSizeBytes,
    )
}

/**
 * MediaProvider can stamp DATE_MODIFIED in the second before the wall-clock
 * value stored by compressedEntity. With the byte count unchanged, a one
 * second skew is the same overwrite, not a new file change — normalise it so
 * neither the diff nor the OCR-invalidation decision sees a phantom edit.
 */
internal fun normalizedFresh(old: PhotoEntity, fresh: PhotoEntity): PhotoEntity =
    if (
        old.compressedAtMs != null &&
        fresh.sizeBytes == old.sizeBytes &&
        kotlin.math.abs(fresh.dateModifiedMs - old.dateModifiedMs) <= 1_000L
    ) {
        fresh.copy(dateModifiedMs = old.dateModifiedMs)
    } else {
        fresh
    }

/**
 * Merge a freshly queried row into the indexed state; null when the merged row
 * would be identical to [old] and must not be written or counted.
 *
 * The incremental query intentionally uses `date_modified >= checkpoint` so
 * edits inside the checkpoint's second are not missed. That re-queries the
 * boundary row on every sync. A compressed photo always looks changed there
 * because MediaProvider rewrote its DATE_TAKEN — preserving the original date
 * turns it back into the exact row we already have. Writing it again reported
 * a phantom "updated 1" on every pull (and needlessly rewrote OCR state).
 */
internal fun mergeIndexedPhoto(old: PhotoEntity, fresh: PhotoEntity): PhotoEntity? {
    val effectiveFresh = normalizedFresh(old, fresh)
    val merged = when {
        old.fileChanged(effectiveFresh) ->
            preserveCompressionMetadata(old, effectiveFresh).copy(
                originalBackupId = old.originalBackupId,
                originalBackupSizeBytes = old.originalBackupSizeBytes,
                originalBackupName = old.originalBackupName,
                backupOfPhotoId = old.backupOfPhotoId,
            )
        old.metadataChanged(effectiveFresh) ->
            preserveCompressionMetadata(old, effectiveFresh).copy(
                styleTag = old.styleTag,
                ocrStatus = old.ocrStatus,
                originalBackupId = old.originalBackupId,
                originalBackupSizeBytes = old.originalBackupSizeBytes,
                originalBackupName = old.originalBackupName,
                backupOfPhotoId = old.backupOfPhotoId,
            )
        else -> return null
    }
    return merged.takeIf { it != old }
}

/**
 * MediaStore → Room indexer (docs/PLAN.md phase 1).
 *
 * Every sync reconciles light metadata for *all* images instead of trusting
 * `_ID`/`DATE_MODIFIED` checkpoints: gallery renames and moves keep both
 * unchanged, and MediaStore can insert rows whose `DATE_MODIFIED` predates
 * the previous sync. Before diffing against Room, `MediaStoreReconciler`
 * checks MediaStore directories against the filesystem so MediaStore ghost
 * rows (backing file deleted without MediaStore noticing) are pruned and
 * unscanned files on disk are scanned into MediaStore. Full rows are fetched
 * only for new or drifted ids; OCR state and original capture dates survive
 * metadata drift.
 *
 * - Blocklisted folders and `.nomedia` directories are skipped and removed
 *   from the index if photos are moved into them.
 * - Only images are synced; videos are ignored and legacy video rows removed.
 */
class MediaStoreIndexer(
    private val context: Context,
    private val photoDao: PhotoDao,
    private val ocrLineDao: OcrLineDao,
    searchDao: SearchDao,
    private val settings: SettingsStore,
    private val embeddingDao: EmbeddingDao? = null,
) {
    private val docWriter = SearchDocWriter(photoDao, searchDao)
    /** Per-process cooldown of paths already handed to MediaScanner (see B92). */
    private val lastScanAttemptMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        val blocklist = settings.blocklistOnce()
        val originalsDir = OriginalsAlbum.directory(settings.originalsAlbumName.first())
        val state = settings.indexStateOnce()
        val store = MediaStoreRow.filesCollection()
        val (sel, selArgs) = MediaStoreRow.mediaSelection()
        val hiddenPath = { path: String ->
            Blocklist.isHidden(path) || Blocklist.isBlocked(path, blocklist)
        }

        // --- reconciliation pass: light scan of every image + indexed row --
        fun readStoreRows(): Pair<ArrayList<StoreMeta>, Boolean> {
            val rows = ArrayList<StoreMeta>(2048)
            var complete = false
            context.contentResolver.query(
                store,
                MediaStoreRow.LIGHT_PROJECTION,
                sel,
                selArgs,
                null,
            )?.use { c ->
                complete = true
                while (c.moveToNext()) {
                    MediaStoreRow.lightFromCursor(c)?.let { rows.add(it) }
                }
            }
            return rows to complete
        }

        val (initialRows, initialComplete) = readStoreRows()
        val removedGhosts = if (initialComplete) {
            MediaStoreReconciler(context).repairMediaStore(
                initialRows,
                hiddenPath,
                lastScanAttemptMs,
            )
        } else {
            emptySet()
        }
        val (refreshedRows, refreshedComplete) = readStoreRows()
        val storeRows = refreshedRows.filterTo(ArrayList(refreshedRows.size)) {
            it.id !in removedGhosts
        }
        // `refreshedComplete` is true only when MediaStore's query succeeded. If
        // every image really was removed between the two scans, the refreshed
        // query still completes with 0 rows, which is a complete scan result.
        val storeComplete = refreshedComplete &&
            (refreshedRows.isNotEmpty() || initialRows.size == removedGhosts.size)
        val indexed = buildList {
            var offset = 0
            while (true) {
                val page = photoDao.lightRefs(PagedIds.PAGE_SIZE, offset)
                addAll(
                    page.map {
                        IndexedMeta(
                            id = it.id,
                            relativePath = it.relativePath,
                            displayName = it.displayName,
                            dateModifiedMs = it.dateModifiedMs,
                            sizeBytes = it.sizeBytes,
                            compressed = it.compressedAtMs != null,
                            isVideo = it.isVideo,
                        )
                    },
                )
                if (page.size < PagedIds.PAGE_SIZE) break
                offset += page.size
            }
        }
        val plan = planSync(
            store = storeRows,
            indexed = indexed,
            // When every image in MediaStore was a ghost that we just removed,
            // `storeRows` can be empty for a real, completed scan — still allow
            // `planSync` to delete the matching indexed ghost rows.
            storeComplete = storeComplete,
            isHiddenPath = hiddenPath,
        )

        // --- fetch full rows only for new or drifted ids -------------------
        val existing = if (plan.toFetch.isNotEmpty()) {
            plan.toFetch.chunked(900)
                .flatMap { photoDao.byIds(it) }
                .associateBy { it.id }
        } else {
            emptyMap<Long, PhotoEntity>()
        }
        val changed = ArrayList<PhotoEntity>()
        val staleIds = ArrayList<Long>() // file content changed → OCR state void
        for (chunk in plan.toFetch.chunked(900)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = arrayOf("1", *chunk.map { it.toString() }.toTypedArray())
            context.contentResolver.query(
                store,
                MediaStoreRow.PROJECTION,
                "media_type=? AND _id IN ($placeholders)",
                args,
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val row = MediaStoreRow.Row.fromCursor(c) ?: continue
                    // The folder may have become hidden between the two scans.
                    if (hiddenPath(row.relativePath)) continue
                    val old = existing[row.id]
                    if (old == null) {
                        val fresh = row.toEntity().let { entity ->
                            // A sync can race the insert of a published original;
                            // link it from its display name so it never enters the gallery.
                            if (row.relativePath.equals(originalsDir, ignoreCase = true)) {
                                entity.copy(backupOfPhotoId = OriginalsAlbum.linkedPhotoId(row.displayName))
                            } else {
                                entity
                            }
                        }
                        changed.add(fresh)
                        // Original copies never carry OCR text to invalidate.
                        if (fresh.backupOfPhotoId == null) staleIds.add(row.id)
                        continue
                    }
                    val fresh = normalizedFresh(old, row.toEntity())
                    // mergeIndexedPhoto keeps OCR state and the original capture
                    // date, and drops rows that merge back into exactly what we
                    // already have.
                    val merged = mergeIndexedPhoto(old, fresh) ?: continue
                    changed.add(merged)
                    // A real file change voids OCR text and style tag; a
                    // metadata-only drift (rename/move) does not.
                    if (old.fileChanged(fresh)) staleIds.add(row.id)
                }
            }
        }

        if (plan.toDelete.isNotEmpty()) {
            // Cascades ocr_lines / search_doc / embeddings via FKs. Chunked
            // so a large rescan never hits SQLite's parameter limit.
            for (chunk in plan.toDelete.chunked(900)) {
                photoDao.deleteByIds(chunk)
            }
        }
        if (staleIds.isNotEmpty()) {
            // Drop the FTS docs, stale OCR lines, and stale visual embeddings/shapes
            // so edited or overwritten photos never keep outdated search vectors.
            for (chunk in staleIds.chunked(900)) {
                ocrLineDao.deleteByPhotos(chunk)
                embeddingDao?.deleteByPhotos(chunk)
            }
            docWriter.dropOcrDocs(staleIds)
        }
        if (changed.isNotEmpty()) {
            photoDao.upsertAll(changed)
            docWriter.reindexGalleryDocs(changed.filter { it.backupOfPhotoId == null })
        }

        // Checkpoints are kept for diagnostics/back-compat only; reconciliation
        // no longer relies on them.
        val maxId = maxOf(state.maxIdSeen, storeRows.maxOfOrNull { it.id } ?: 0L)
        val maxModified = maxOf(
            state.maxModifiedSec,
            storeRows.maxOfOrNull { it.dateModifiedMs / 1000L } ?: 0L,
        )
        settings.saveIndexState(IndexState(maxIdSeen = maxId, maxModifiedSec = maxModified))
        SyncResult(
            inserted = changed.count { existing[it.id] == null },
            updated = changed.count { existing[it.id] != null },
            deleted = plan.toDelete.size,
            blocked = plan.blocked,
        )
    }
}
