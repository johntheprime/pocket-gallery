package com.pocketgallery.data.media

import android.content.Context
import android.database.Cursor
import android.provider.MediaStore
import com.pocketgallery.data.db.dao.AlbumDao
import com.pocketgallery.data.db.dao.PhotoDao
import com.pocketgallery.data.db.dao.SearchDao
import com.pocketgallery.data.db.entity.AlbumEntity
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.model.StyleTag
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

        val store = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.DATE_TAKEN,
        )
        val selection = "(media_type=? OR media_type=?) AND (_id > ? OR date_modified >= ?)"
        val args = arrayOf(
            "1",
            "3",
            state.maxIdSeen.toString(),
            state.maxModifiedSec.toString(),
        )

        // --- incremental pass: new + edited rows -------------------------
        val incoming = ArrayList<Row>(1024)
        var blocked = 0
        context.contentResolver.query(store, projection, selection, args, null)?.use { c ->
            while (c.moveToNext()) {
                val row = Row.fromCursor(c) ?: continue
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
        val storeIds = HashSet<Long>(2048)
        context.contentResolver.query(
            store,
            arrayOf(MediaStore.MediaColumns._ID),
            "(media_type=? OR media_type=?)",
            arrayOf("1", "3"),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                storeIds.add(c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)))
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

    /** Raw MediaStore row before it becomes a [PhotoEntity]. */
    private data class Row(
        val id: Long,
        val mime: String,
        val isVideo: Boolean,
        val sizeBytes: Long,
        val width: Int,
        val height: Int,
        val bucketId: String,
        val bucketName: String,
        val relativePath: String,
        val displayName: String,
        val dateModifiedSec: Long,
        val dateTakenMs: Long?,
    ) {
        val isNomediaDir: Boolean get() = relativePath.contains(NOMEDIA)

        /** Month grouping uses DATE_TAKEN with DATE_MODIFIED as fallback. */
        val dateTakenOrModifiedMs: Long get() = dateTakenMs ?: (dateModifiedSec * 1000L)

        fun toEntity(): PhotoEntity = PhotoEntity(
            id = id,
            bucketId = bucketId,
            bucketName = bucketName,
            relativePath = relativePath,
            displayName = displayName,
            mime = mime,
            isVideo = isVideo,
            width = width,
            height = height,
            sizeBytes = sizeBytes,
            dateTakenMs = dateTakenOrModifiedMs,
            dateModifiedMs = dateModifiedSec * 1000L,
            styleTag = guessStyle().name,
            ocrStatus = OcrStatus.NOT_RUN.name,
            archived = false,
        )

        /** Cheap heuristic: screenshot-looking bucket/path. */
        fun guessStyle(): StyleTag =
            if ((relativePath + bucketName).contains("screenshot", ignoreCase = true)) {
                StyleTag.SCREENSHOTISH
            } else {
                StyleTag.UNKNOWN
            }

        companion object {
            private const val NOMEDIA = ".nomedia"

            fun fromCursor(c: Cursor): Row? {
                val idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                if (c.isNull(idIdx)) return null
                val takenIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                return Row(
                    id = c.getLong(idIdx),
                    mime = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)) ?: "",
                    isVideo = c.getInt(c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)) ==
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                    sizeBytes = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)),
                    width = c.getInt(c.getColumnIndexOrThrow(MediaStore.MediaColumns.WIDTH)),
                    height = c.getInt(c.getColumnIndexOrThrow(MediaStore.MediaColumns.HEIGHT)),
                    bucketId = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_ID)) ?: "",
                    bucketName = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)) ?: "",
                    relativePath = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)) ?: "",
                    displayName = c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: "",
                    dateModifiedSec = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)),
                    dateTakenMs = if (takenIdx >= 0 && !c.isNull(takenIdx)) c.getLong(takenIdx) else null,
                )
            }
        }
    }
}

/** Content-affecting fields only: when these change, OCR state is void. */
private fun PhotoEntity.fileChanged(other: PhotoEntity): Boolean =
    sizeBytes != other.sizeBytes || dateModifiedMs != other.dateModifiedMs

private fun PhotoEntity.metadataChanged(other: PhotoEntity): Boolean =
    bucketId != other.bucketId ||
        bucketName != other.bucketName ||
        relativePath != other.relativePath ||
        displayName != other.displayName ||
        mime != other.mime ||
        width != other.width ||
        height != other.height ||
        dateTakenMs != other.dateTakenMs
