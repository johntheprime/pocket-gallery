package com.pocketgallery.detection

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
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.detection.ObjectSummary

/**
 * Background object-detection indexer for an optional user-imported YOLO
 * model. Resumable via per-photo scan rows and cancellable; completely dormant
 * when no YOLO model is installed.
 */
class ObjectIndexWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val pipeline = Container.objectPipeline
        if (!pipeline.isAvailable()) return Result.success()
        val total = pipeline.pendingCount()
        if (total == 0) return Result.success()
        try {
            runCatching { setForeground(buildForegroundInfo(0, total)) }
            var lastNotified = -1
            val summary = pipeline.scanAll(
                onProgress = { done, t ->
                    if (done - lastNotified >= PROGRESS_STEP) {
                        lastNotified = done
                        runCatching {
                            notificationManager().notify(
                                NOTIFICATION_ID,
                                scanningNotification(done, t),
                            )
                        }
                    }
                },
                isCancelled = { isStopped },
            )
            if (isStopped) {
                notificationManager().cancel(NOTIFICATION_ID)
                return Result.success()
            }
            notificationManager().notify(NOTIFICATION_ID, doneNotification(summary))
            return Result.success(
                workDataOf(
                    KEY_DONE to summary.processed,
                    KEY_OBJECTS to summary.objects,
                    KEY_FAILED to summary.failed,
                ),
            )
        } catch (_: Throwable) {
            return Result.retry()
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
            .setContentTitle(applicationContext.getString(R.string.notif_object_title))
            .setContentText("$done / $total")
            .setOngoing(true)
            .setSilent(true)
            .setProgress(total, done, false)
            .build()
    }

    private fun doneNotification(summary: ObjectSummary): Notification {
        ensureChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_object_done))
            .setContentText(
                applicationContext.getString(
                    R.string.notif_object_summary,
                    summary.photosWithObjects,
                    summary.objects,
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
                    applicationContext.getString(R.string.notif_channel_object),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun notificationManager(): NotificationManager =
        applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val UNIQUE_WORK = "object-index"
        const val NOTIFICATION_ID = 4713
        const val CHANNEL_ID = "object-index"
        const val KEY_DONE = "done"
        const val KEY_OBJECTS = "objects"
        const val KEY_FAILED = "failed"
        private const val PROGRESS_STEP = 10

        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ObjectIndexWorker>().build(),
            )
        }

        /** Stops a running scan before the active model/index is replaced. */
        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK)
        }

        /** Restarts the job (e.g. after switching model) so the old scan stops. */
        fun enqueueReplace(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ObjectIndexWorker>().build(),
            )
        }
    }
}
