package com.pocketgallery.embedding

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.embedding.EmbedSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Background embedding indexer (semantic / natural-language image search).
 * Resumable by construction (per-photo rows upserted); cancellable.
 */
class EmbeddingIndexWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val pipeline = Container.embeddingPipeline
        if (!pipeline.isAvailable()) return Result.success()
        // A recipe change invalidates the stored rows; check before the count so
        // the rebuild is not skipped as "nothing pending".
        runCatching { pipeline.ensureIndexFingerprint() }
        val total = pipeline.pendingCount()
        if (total == 0) {
            Container.settings.setPendingEmbedScanTotal(0)
            return Result.success()
        }

        Container.settings.setPendingEmbedScanTotal(total.toLong())
        try {
            runCatching { setForeground(buildForegroundInfo(0, total)) }

            var lastNotified = -1
            val summary = pipeline.scanAll(
                onProgress = { done, t ->
                    if (done - lastNotified >= PROGRESS_STEP) {
                        lastNotified = done
                        runCatching {
                            notificationManager().notify(NOTIFICATION_ID, scanningNotification(done, t))
                        }
                    }
                },
                isCancelled = { isStopped },
            )
            if (isStopped) {
                notificationManager().cancel(NOTIFICATION_ID)
                return Result.success()
            }
            android.util.Log.d(
                "EmbeddingIndexWorker",
                "scan done processed=${summary.processed} embedded=${summary.embedded} " +
                    "failed=${summary.failed} skipped=${summary.skipped}",
            )
            notificationManager().notify(NOTIFICATION_ID, doneNotification(summary))
            return Result.success(
                workDataOf(
                    KEY_DONE to summary.processed,
                    KEY_EMBEDDED to summary.embedded,
                    KEY_FAILED to summary.failed,
                ),
            )
        } finally {
            Container.settings.setPendingEmbedScanTotal(0)
        }
    }

    private fun buildForegroundInfo(done: Int, total: Int): ForegroundInfo =
        ForegroundInfo(
            NOTIFICATION_ID,
            scanningNotification(done, total),
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )

    private fun scanningNotification(done: Int, total: Int): Notification {
        ensureChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_embed_title))
            .setContentText("$done / $total")
            .setOngoing(true)
            .setSilent(true)
            .setProgress(total, done, false)
            .build()
    }

    private fun doneNotification(summary: EmbedSummary): Notification {
        ensureChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_embed_done))
            .setContentText(
                applicationContext.getString(
                    R.string.embed_done_summary,
                    summary.embedded,
                    summary.failed,
                ),
            )
            .setAutoCancel(true)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager().createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.notif_channel_embed),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun notificationManager(): NotificationManager =
        applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val UNIQUE_WORK = "embed-index"
        const val NOTIFICATION_ID = 4712
        const val CHANNEL_ID = "embed-index"
        const val KEY_DONE = "done"
        const val KEY_EMBEDDED = "embedded"
        const val KEY_FAILED = "failed"
        private const val PROGRESS_STEP = 10

        /**
         * Ensures a runnable semantic-index pass exists. Leaves a currently
         * running pass alone; otherwise replaces queued work with a fresh
         * immediate request. This clears WorkManager's exponential retry backoff
         * accumulated when the process was killed/swiped away mid-pass — KEEP
         * would preserve that backed-off request and leave pending photos idle
         * for hours (even while OCR is running).
         */
        suspend fun enqueue(context: Context) {
            val workManager = WorkManager.getInstance(context)
            val states = withContext(Dispatchers.IO) {
                runCatching {
                    workManager.getWorkInfosForUniqueWork(UNIQUE_WORK).get()
                }.getOrDefault(emptyList()).map { it.state }
            }
            if (!shouldStartEmbeddingPass(states)) return
            workManager.enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<EmbeddingIndexWorker>().build(),
            )
        }

        /** Stops a running scan before the active model/index is replaced. */
        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK)
        }

        /** Cancels unique embedding work and waits briefly for any RUNNING pass to drain. */
        suspend fun cancelAndAwait(context: Context, timeoutMs: Long = 3_000L) {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(UNIQUE_WORK)
            withContext(Dispatchers.IO) {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val running = runCatching {
                        workManager.getWorkInfosForUniqueWork(UNIQUE_WORK).get()
                            .any { isEmbeddingWorkRunning(it.state) }
                    }.getOrDefault(false)
                    if (!running) break
                    kotlinx.coroutines.delay(50L)
                }
            }
        }

        /** Restarts the job (e.g. after switching model) so the old scan stops. */
        fun enqueueReplace(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<EmbeddingIndexWorker>().build(),
            )
        }
    }
}

/** True only while the worker is actually running; queued/backed-off work is not progress. */
internal fun isEmbeddingWorkRunning(state: WorkInfo.State): Boolean =
    state == WorkInfo.State.RUNNING

/**
 * A semantic-index request should be queued unless a pass is already running.
 * ENQUEUED work is replaced (not kept) so WorkManager retry backoff from an
 * interrupted process cannot park indexing for hours.
 */
internal fun shouldStartEmbeddingPass(states: List<WorkInfo.State>): Boolean =
    states.none { isEmbeddingWorkRunning(it) }
