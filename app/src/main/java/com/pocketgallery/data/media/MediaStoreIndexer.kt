package com.pocketgallery.data.media

import android.content.Context
import com.pocketgallery.data.db.PagedIds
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
 * Incremental MediaStore → Room indexer (docs/PLAN.md phase 1).
 *
 * - Incremental pass keyed on `_ID` (new rows) + `DATE_MODIFIED` (edits),
 *   diffed against the DB so untouched rows are never rewritten.
 * - A full `_ID` projection runs every sync to detect deletions.
 * - Blocklisted folders and `.nomedia` directories are skipped.
 * - Only images are synced; videos are ignored and legacy video rows are
 *   removed during the deletion pass.
 */
class MediaStoreIndexer(
    private val context: Context,
    private val photoDao: PhotoDao,
    private val ocrLineDao: OcrLineDao,
    searchDao: SearchDao,
    private val settings: SettingsStore,
) {
    private val docWriter = SearchDocWriter(photoDao, searchDao)

    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        val blocklist = settings.blocklistOnce()
        val originalsDir = OriginalsAlbum.directory(settings.originalsAlbumName.first())
        val state = settings.indexStateOnce()

        val store = MediaStoreRow.filesCollection()
        val selection = "media_type=? AND (_id > ? OR date_modified >= ?)"
        val args = arrayOf(
            "1",
            state.maxIdSeen.toString(),
            state.maxModifiedSec.toString(),
        )

        // --- incremental pass: new + edited rows -------------------------
        val incoming = ArrayList<MediaStoreRow.Row>(1024)
        var blocked = 0
        var maxId = state.maxIdSeen
        var maxModified = state.maxModifiedSec
        context.contentResolver.query(store, MediaStoreRow.PROJECTION, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                val row = MediaStoreRow.Row.fromCursor(c) ?: continue
                // Advance the checkpoint for blocked rows too; otherwise a
                // blocklisted row with the highest _ID would keep the window
                // pinned and force a full re-scan on every sync.
                maxId = maxOf(maxId, row.id)
                maxModified = maxOf(maxModified, row.dateModifiedSec)
                if (Blocklist.isHidden(row.relativePath) ||
                    Blocklist.isBlocked(row.relativePath, blocklist)
                ) {
                    blocked++
                    continue
                }
                incoming.add(row)
            }
        }

        val existing = if (incoming.isNotEmpty()) {
            incoming.map { it.id }.chunked(900)
                .flatMap { photoDao.byIds(it) }
                .associateBy { it.id }
        } else {
            emptyMap<Long, PhotoEntity>()
        }
        val changed = ArrayList<PhotoEntity>()
        val staleIds = ArrayList<Long>() // file content changed → OCR state void

        for (row in incoming) {
            val old = existing[row.id]
            if (old == null) {
                val fresh = row.toEntity().let { entity ->
                    // A sync can race the insert of a published original; link
                    // it from its display name so it never enters the gallery.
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
            // mergeIndexedPhoto keeps OCR state and the original capture date,
            // and drops re-queried boundary rows that merge back into exactly
            // what we already have.
            val merged = mergeIndexedPhoto(old, fresh) ?: continue
            changed.add(merged)
            // A real file change voids OCR text and style tag; a metadata-only
            // drift does not.
            if (old.fileChanged(fresh)) staleIds.add(row.id)
        }

        if (staleIds.isNotEmpty()) {
            // Drop the FTS docs AND the stale lines; otherwise old text is
            // still shown in the viewer's text tab after the file changed.
            for (chunk in staleIds.chunked(900)) {
                ocrLineDao.deleteByPhotos(chunk)
            }
            docWriter.dropOcrDocs(staleIds)
        }
        if (changed.isNotEmpty()) {
            photoDao.upsertAll(changed)
            docWriter.reindexGalleryDocs(changed.filter { it.backupOfPhotoId == null })
        }

        // --- deletion pass: cheap full _ID projection --------------------
        val (sel, selArgs) = MediaStoreRow.mediaSelection()
        val storeIds = HashSet<Long>(2048)
        var projectionOk = false
        context.contentResolver.query(
            store,
            arrayOf(android.provider.MediaStore.MediaColumns._ID),
            sel,
            selArgs,
            null,
        )?.use { c ->
            projectionOk = true
            while (c.moveToNext()) {
                storeIds.add(c.getLong(c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns._ID)))
            }
        }
        // Guard: a failed/empty projection must never wipe the whole index.
        // Keep the blocklist check here (as well as in the incremental pass):
        // blocked rows still exist in MediaStore, so an id-only diff would
        // leave them visible in the grid forever.
        // Page the id/path projection too: a 10k-row cursor can overflow even
        // for two columns when paths are long.
        val indexed = buildList {
            var offset = 0
            while (true) {
                val page = photoDao.idAndPaths(PagedIds.PAGE_SIZE, offset)
                addAll(page)
                if (page.size < PagedIds.PAGE_SIZE) break
                offset += page.size
            }
        }
        val deletedIds = indexed.filter { row ->
            // Videos are no longer synced; drop legacy rows even if the
            // image-only projection is empty or failed.
            row.isVideo ||
                (projectionOk && storeIds.isNotEmpty() && (
                    row.id !in storeIds ||
                        Blocklist.isBlocked(row.relativePath, blocklist) ||
                        row.relativePath.contains(Blocklist.NOMEDIA_MARKER, ignoreCase = true)
                ))
        }.map { it.id }
        if (deletedIds.isNotEmpty()) {
            // Cascades ocr_lines / search_doc / embeddings via FKs. Chunked
            // so a large rescan never hits SQLite's parameter limit.
            for (chunk in deletedIds.chunked(900)) {
                photoDao.deleteByIds(chunk)
            }
        }

        settings.saveIndexState(IndexState(maxIdSeen = maxId, maxModifiedSec = maxModified))
        SyncResult(
            inserted = changed.count { existing[it.id] == null },
            updated = changed.count { existing[it.id] != null },
            deleted = deletedIds.size,
            blocked = blocked,
        )
    }


}
