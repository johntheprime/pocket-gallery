package com.pocketgallery.ocr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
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
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrPipeline
import com.pocketgallery.data.ocr.ScanSummary

/**
 * Manual OCR batch (docs/PLAN.md phase 3): resumable — a killed scan resumes
 * because status is persisted per photo; the UI reads live progress from the
 * DB (pending count) + the persisted scan total, not from worker state.
 */
class OcrScanWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val requested = OcrEngineChoice.fromKey(inputData.getString(KEY_ENGINE))
        val pipeline = Container.createOcrPipeline(requested)
        val total = pipeline.pendingCount()
        Container.settings.setPendingOcrScanTotal(total.toLong())
        if (total == 0) {
            Container.settings.setPendingOcrScanTotal(0)
            return Result.success()
        }

        runCatching { setForeground(buildForegroundInfo(0, total)) }

        var lastNotified = -1
        val summary = pipeline.scanAll(
            onProgress = { done, t ->
                if (done - lastNotified >= PROGRESS_STEP) {
                    lastNotified = done
                    // Notification updates are non-suspending; worker/UI progress
                    // itself is read from the DB (pending count) — see ScanViewModel.
                    runCatching { notificationManager().notify(NOTIFICATION_ID, scanningNotification(done, t)) }
                }
            },
            isCancelled = { isStopped },
        )
        if (isStopped) {
            // User cancelled: drop the foreground notification and bookkeeping
            // instead of reporting a completed scan.
            Container.settings.setPendingOcrScanTotal(0)
            notificationManager().cancel(NOTIFICATION_ID)
            return Result.success()
        }
        Container.settings.setPendingOcrScanTotal(0)
        notificationManager().notify(
            NOTIFICATION_ID,
            doneNotification(summary),
        )
        return Result.success(
            workDataOf(
                KEY_DONE to summary.processed,
                KEY_WITH_TEXT to summary.withText,
                KEY_WATERMARK to summary.watermarkOnly,
                KEY_FAILED to summary.failed,
            ),
        )
    }

    private fun buildForegroundInfo(done: Int, total: Int): ForegroundInfo =
        ForegroundInfo(NOTIFICATION_ID, scanningNotification(done, total), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

    private fun scanningNotification(done: Int, total: Int): Notification {
        ensureChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_scan_title))
            .setContentText("$done / $total")
            .setOngoing(true)
            .setSilent(true)
            .setProgress(total, done, false)
            .build()
    }

    private fun doneNotification(summary: ScanSummary): Notification {
        ensureChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_scan_done))
            .setContentText(
                applicationContext.getString(
                    R.string.scan_done_summary,
                    summary.withText,
                    summary.watermarkOnly,
                    summary.failed,
                ),
            )
            .setAutoCancel(true)
            .build()
    }

    private fun ensureChannel() {
        val manager = notificationManager()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.notif_channel_scan),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun notificationManager(): NotificationManager =
        applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        const val UNIQUE_WORK = "ocr-scan"
        const val NOTIFICATION_ID = 4711
        const val CHANNEL_ID = "scan"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_WITH_TEXT = "withText"
        const val KEY_WATERMARK = "watermark"
        const val KEY_FAILED = "failed"
        const val KEY_ENGINE = "engine"
        private const val PROGRESS_STEP = 5

        /**
         * Auto OCR and manual re-runs share one queue (KEEP = no duplicates).
         * [engine] overrides the default OCR engine for this pass only.
         */
        fun enqueue(context: Context, engine: OcrEngineChoice? = null) {
            val request = OneTimeWorkRequestBuilder<OcrScanWorker>()
                .apply {
                    if (engine != null) setInputData(workDataOf(KEY_ENGINE to engine.key))
                }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }
    }
}
