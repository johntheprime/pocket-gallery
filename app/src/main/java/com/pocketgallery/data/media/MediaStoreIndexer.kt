package com.pocketgallery.data.media

import android.content.Context
import com.pocketgallery.data.db.dao.AlbumDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.SearchDao
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.search.SearchDocWriter
import com.pocketgallery.data.settings.IndexState
import com.pocketgallery.data.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SyncResult(
    val inserted: Int,
    val updated: Int,
    val deleted: Int,
    val blocked: Int,
)

/**
 * Incremental MediaStore → Room indexer (docs/PLAN.md phase 1).
 *
 * - Incremental pass keyed on `_ID` (new rows) + `DATE_MODIFIED` (edits),
 *   diffed against the DB so untouched rows are never rewritten.
 * - A full `_ID` projection runs every sync to detect deletions.
 * - Blocklisted folders and `.nomedia` directories are skipped.
 * - Videos are indexed read-only (view/delete/album only, never OCR/compress).
 * - System albums track MediaStore buckets, including renames.
 */
class MediaStoreIndexer(
    private val context: Context,
    private val photoDao: PhotoDao,
    private val albumDao: AlbumDao,
    searchDao: SearchDao,
    private val settings: SettingsStore,
) {
    private val docWriter = SearchDocWriter(photoDao, albumDao, searchDao)

    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        val blocklist = settings.blocklistOnce()
        val state = settings.indexStateOnce()

        val store = MediaStoreRow.filesCollection()
        val selection = "(media_type=? OR media_type=?) AND (_id > ? OR date_modified >= ?)"
        val args = arrayOf(
            "1",
            "3",
            state.maxIdSeen.toString(),
            state.maxModifiedSec.toString(),
        )

        // --- incremental pass: new + edited rows -------------------------
        val incoming = ArrayList<MediaStoreRow.Row>(1024)
        var blocked = 0
        context.contentResolver.query(store, MediaStoreRow.PROJECTION, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                val row = MediaStoreRow.Row.fromCursor(c) ?: continue
                if (row.isNomediaDir || Blocklist.isBlocked(row.relativePath, blocklist)) {
                    blocked++
                    continue
                }
                incoming.add(row)
            }
        }

        val existing = photoDao.all().associateBy { it.id }
        val changed = ArrayList<PhotoEntity>()
        val staleIds = ArrayList<Long>() // file content changed → OCR state void
        var maxId = state.maxIdSeen
        var maxModified = state.maxModifiedSec

        for (row in incoming) {
            maxId = maxOf(maxId, row.id)
            maxModified = maxOf(maxModified, row.dateModifiedSec)
            val old = existing[row.id]
            val fresh = row.toEntity()
            when {
                old == null -> {
                    changed.add(fresh)
                    staleIds.add(row.id)
                }
                old.fileChanged(fresh) -> {
                    // The file changed underneath us: OCR text, style tag and
                    // archive state are all stale.
                    changed.add(fresh)
                    staleIds.add(row.id)
                }
                old.metadataChanged(fresh) -> {
                    // Metadata-only drift; preserve archive/OCR state.
                    changed.add(
                        fresh.copy(
                            styleTag = old.styleTag,
                            ocrStatus = old.ocrStatus,
                            archived = old.archived,
                        ),
                    )
                }
            }
        }

        if (staleIds.isNotEmpty()) {
            docWriter.dropOcrDocs(staleIds)
        }
        if (changed.isNotEmpty()) {
            photoDao.upsertAll(changed)
            docWriter.reindexGalleryDocs(changed)
        }

        // --- deletion pass: cheap full _ID projection --------------------
        val (sel, selArgs) = MediaStoreRow.mediaSelection()
        val storeIds = HashSet<Long>(2048)
        context.contentResolver.query(
            store,
            arrayOf(android.provider.MediaStore.MediaColumns._ID),
            sel,
            selArgs,
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                storeIds.add(c.getLong(c.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns._ID)))
            }
        }
        val deletedIds = existing.keys.filterNot { it in storeIds }
        if (deletedIds.isNotEmpty()) {
            // Cascades ocr_lines / album_members / search_doc via FKs.
            photoDao.deleteByIds(deletedIds)
        }

        // --- system albums track buckets ---------------------------------
        syncSystemAlbums()

        settings.saveIndexState(IndexState(maxIdSeen = maxId, maxModifiedSec = maxModified))
        SyncResult(
            inserted = changed.count { existing[it.id] == null },
            updated = changed.count { existing[it.id] != null },
            deleted = deletedIds.size,
            blocked = blocked,
        )
    }

    /** Insert missing system albums; rename when MediaStore renamed a bucket. */
    private suspend fun syncSystemAlbums() {
        for (bucket in photoDao.distinctBuckets()) {
            val current = albumDao.systemByBucket(bucket.bucketId)
            when {
                current == null -> insertSystemAlbumSafely(bucket)
                current.name != bucket.bucketName ->
                    albumDao.update(current.copy(name = bucket.bucketName))
            }
        }
    }

    /**
     * `albums.name` is unique; if the user already created a custom album with
     * this name, disambiguate with the bucket id instead of failing the sync.
     */
    private suspend fun insertSystemAlbumSafely(bucket: PhotoDao.BucketRef) {
        val now = System.currentTimeMillis()
        runCatching {
            albumDao.insert(
                AlbumEntity(
                    name = bucket.bucketName,
                    isSystem = true,
                    bucketId = bucket.bucketId,
                    createdAtMs = now,
                ),
            )
        }.onFailure {
            runCatching {
                albumDao.insert(
                    AlbumEntity(
                        name = "${bucket.bucketName} (${bucket.bucketId})",
                        isSystem = true,
                        bucketId = bucket.bucketId,
                        createdAtMs = now,
                    ),
                )
            }
        }
    }
}
