package com.pocketgallery.data.rules

import android.content.Context
import com.pocketgallery.data.compress.BackupPurge
import com.pocketgallery.data.compress.Compressor
import com.pocketgallery.data.db.dao.OcrLineDao
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.db.entity.RuleEntity
import com.pocketgallery.data.ocr.OcrPipeline
import com.pocketgallery.data.settings.SettingsStore
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * One photo's dry-run plan: the photo plus its projected cumulative actions.
 */
data class PlannedChange(
    val photo: PhotoEntity,
    val actions: List<RuleAction>,
)

data class ExecutionResult(
    val processed: Int,
    val ocrDone: Int,
    val compressed: Int,
    val archived: Int,
    val addedToAlbums: Int,
    val failed: Int,
)

/**
 * Orchestrates rule execution (docs/PLAN.md phase 4): mandatory dry-run
 * preview, then manual apply. Manual "run now" only — no scheduling.
 */
class RuleRunner(
    private val context: Context,
    private val ocrLineDao: OcrLineDao,
    private val ocrPipeline: OcrPipeline,
    private val compressor: Compressor,
    private val settings: SettingsStore,
    private val albumOps: AlbumOps,
) {
    /** photoId → all album ids it belongs to (members + bucket album). */
    suspend fun albumMembership(): Map<Long, Set<Long>> = albumOps.membershipMap()

    /**
     * Mandatory pre-apply preview over the given photos.
     *
     * @param onlyCompress scheduled automation: keep only COMPRESS actions so a
     *        background job can never delete, archive or move photos.
     *        (Archive remains available only through manual rule runs.)
     * @param skipAlreadyCompressed scheduled automation: avoid repeated lossy
     *        re-encodes on every run.
     */
    suspend fun dryRun(
        photos: List<PhotoEntity>,
        rules: List<RuleEntity>,
        membership: Map<Long, Set<Long>>,
        onlyCompress: Boolean = false,
        skipAlreadyCompressed: Boolean = false,
    ): List<PlannedChange> = withContext(Dispatchers.Default) {
        val zone = ZoneId.systemDefault()
        val stats = ocrLineDao.statsForAll().associate { row ->
            row.photoId to OcrStats(row.lineCount, row.charCount)
        }
        photos.asSequence()
            .filter { !skipAlreadyCompressed || it.compressedAtMs == null }
            .mapNotNull { photo ->
                var actions = RuleEngine.evaluate(
                    photo,
                    rules,
                    membership[photo.id] ?: emptySet(),
                    zone,
                    stats[photo.id] ?: OcrStats.EMPTY,
                )
                if (onlyCompress) {
                    actions = actions.filter { it.type == RuleAction.Type.COMPRESS }
                }
                if (actions.isEmpty()) null else PlannedChange(photo, actions)
            }
            .toList()
    }

    /**
     * Apply plans. Rules never delete photos — that action has been removed
     * from the app so nothing is permanently lost.
     */
    suspend fun execute(
        plans: List<PlannedChange>,
        globalTargetKb: Int,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): ExecutionResult = withContext(Dispatchers.IO) {
        var ocrDone = 0
        var compressed = 0
        var archived = 0
        var albumAdds = 0
        var failed = 0
        val total = plans.size
        var done = 0

        for (plan in plans) {
            if (isCancelled()) break
            try {
                // Projection is inside the guard: a malformed/legacy action can
                // never escape and cancel the whole rule run.
                val projection = RuleEngine.project(plan.actions)
                if (projection.ocr && !plan.photo.isVideo) {
                    try {
                        if (ocrPipeline.recognizePhoto(plan.photo.id) !=
                            com.pocketgallery.data.model.OcrStatus.FAILED
                        ) {
                            ocrDone++
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // counted as a failed photo below
                        throw e
                    }
                }
                if (projection.compress && !plan.photo.isVideo) {
                    val target = projection.compressKb ?: globalTargetKb
                    try {
                        compressor.compress(plan.photo, target)
                        compressed++
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    }
                }
                for (albumId in projection.addToAlbums) {
                    if (albumOps.addToAlbum(albumId, plan.photo.id)) albumAdds++
                }
                if (projection.archive) {
                    // Go through the repository so the system album is kept
                    // in step, just like the gallery/detail archive buttons.
                    if (albumOps.setArchived(plan.photo.id, true)) archived++
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
            done++
            onProgress(done, total)
        }
        ExecutionResult(done, ocrDone, compressed, archived, albumAdds, failed)
    }

    /** Backup originals older than the retention window. */
    suspend fun purgeOldBackups(): Int = withContext(Dispatchers.IO) {
        val days = settings.compression.first().backupPurgeDays
        BackupPurge.purge(compressor.backupDir, BackupPurge.cutoffMs(System.currentTimeMillis(), days))
    }

    interface AlbumOps {
        suspend fun membershipMap(): Map<Long, Set<Long>>
        suspend fun addToAlbum(albumId: Long, photoId: Long): Boolean
        /** Returns true when the archived flag was updated in Room. */
        suspend fun setArchived(photoId: Long, archived: Boolean): Boolean
    }
}
