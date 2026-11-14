package com.pocketgallery.data.rules

import android.content.Context
import com.pocketgallery.data.compress.BackupPurge
import com.pocketgallery.data.compress.Compressor
import com.pocketgallery.data.db.dao.PhotoDao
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
    /** Photos to move to the OS trash — the UI launches the trash request. */
    val deletePhotoIds: List<Long>,
)

/**
 * Orchestrates rule execution (docs/PLAN.md phase 4): mandatory dry-run
 * preview, then manual apply. Manual "run now" only — no scheduling.
 */
class RuleRunner(
    private val context: Context,
    private val photoDao: PhotoDao,
    private val ocrPipeline: OcrPipeline,
    private val compressor: Compressor,
    private val settings: SettingsStore,
    private val albumOps: AlbumOps,
) {
    /** photoId → all album ids it belongs to (members + bucket album). */
    suspend fun albumMembership(): Map<Long, Set<Long>> = albumOps.membershipMap()

    /** Mandatory pre-apply preview over the given photos. */
    suspend fun dryRun(
        photos: List<PhotoEntity>,
        rules: List<RuleEntity>,
        membership: Map<Long, Set<Long>>,
    ): List<PlannedChange> = withContext(Dispatchers.Default) {
        val zone = ZoneId.systemDefault()
        photos.mapNotNull { photo ->
            val actions = RuleEngine.evaluate(photo, rules, membership[photo.id] ?: emptySet(), zone)
            if (actions.isEmpty()) null else PlannedChange(photo, actions)
        }
    }

    /**
     * Apply plans. DELETE actions are NOT executed here — they return as
     * [ExecutionResult.deletePhotoIds] so the UI can launch one system trash
     * request (with its own confirmation) for the whole batch.
     */
    suspend fun execute(
        plans: List<PlannedChange>,
        globalTargetKb: Int,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ExecutionResult = withContext(Dispatchers.IO) {
        var ocrDone = 0
        var compressed = 0
        var archived = 0
        var albumAdds = 0
        var failed = 0
        val deleteIds = ArrayList<Long>()
        val total = plans.size
        var done = 0

        for (plan in plans) {
            val projection = RuleEngine.project(plan.actions)
            try {
                if (projection.ocr && !plan.photo.isVideo) {
                    runCatching { ocrPipeline.recognizePhoto(plan.photo.id) }
                        .onSuccess { if (it != com.pocketgallery.data.model.OcrStatus.FAILED) ocrDone++ }
                }
                if (projection.compressKb != null && !plan.photo.isVideo) {
                    val target = projection.compressKb ?: globalTargetKb
                    runCatching { compressor.compress(plan.photo, target) }
                        .onSuccess { compressed++ }
                }
                for (albumId in projection.addToAlbums) {
                    if (albumOps.addToAlbum(albumId, plan.photo.id)) albumAdds++
                }
                if (projection.archive) {
                    photoDao.setArchived(listOf(plan.photo.id), true)
                    archived++
                }
                if (projection.delete) deleteIds.add(plan.photo.id)
            } catch (e: Exception) {
                failed++
            }
            done++
            onProgress(done, total)
        }
        ExecutionResult(done, ocrDone, compressed, archived, albumAdds, failed, deleteIds)
    }

    /** Backup originals older than the retention window. */
    suspend fun purgeOldBackups(): Int = withContext(Dispatchers.IO) {
        val days = settings.compression.first().backupPurgeDays
        BackupPurge.purge(compressor.backupDir, BackupPurge.cutoffMs(System.currentTimeMillis(), days))
    }

    interface AlbumOps {
        suspend fun membershipMap(): Map<Long, Set<Long>>
        suspend fun addToAlbum(albumId: Long, photoId: Long): Boolean
    }
}
