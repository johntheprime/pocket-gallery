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
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.ocr.OcrBatteryAction
import com.pocketgallery.data.ocr.OcrBatteryGate
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrPipeline
import com.pocketgallery.data.ocr.ScanSummary
import com.pocketgallery.detection.ObjectIndexWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Manual OCR batch (docs/PLAN.md phase 3): resumable — a killed scan resumes
 * because status is persisted per photo; the UI reads live progress from the
 * DB (pending count) + the persisted scan total, not from worker state.
 *
 * A watchdog stops the scan if no photo completes for [STALL_TIMEOUT_MS].
 * While OCR runs, the foreground Activity keeps the display on and dims it to
 * minimum brightness after 5 minutes of user inactivity. The battery gate warns
 * below 30% (unplugged) and stops automatic OCR at 25%.
 */
class OcrScanWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val screens = OcrScreenKeeper.acquire()
        val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val isAutomatic = TAG_AUTO in tags
        val batteryStopped = AtomicBoolean(false)
        try {
            val initialBattery = OcrBatteryGate.readSnapshot(applicationContext)
            val initialGateOn = Container.settings.automationOnce().ocrBatteryGateEnabled
            if (isAutomatic && OcrBatteryGate.blocksAutoStart(initialBattery, initialGateOn)) {
                // Already at/below the stop threshold unplugged: do not burn
                // battery starting an automatic pass; tell the user to charge.
                Container.settings.setPendingOcrScanTotal(0)
                notificationManager().cancel(NOTIFICATION_ID)
                postBatteryStoppedNotification(initialBattery.percent)
                return Result.success()
            }
            notificationManager().cancel(BATTERY_STOP_NOTIFICATION_ID)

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
            val lastProgressAt = AtomicLong(System.currentTimeMillis())
            val stalled = AtomicBoolean(false)
            val watchdog = watchdogScope.launch {
                while (isActive) {
                    delay(WATCHDOG_CHECK_MS)
                    if (System.currentTimeMillis() - lastProgressAt.get() >= STALL_TIMEOUT_MS) {
                        stalled.set(true)
                        break
                    }
                }
            }
            val batteryMonitor = watchdogScope.launch {
                var lastWarnPostedPercent = -1
                while (isActive) {
                    val gateOn = runCatching {
                        Container.settings.automationOnce().ocrBatteryGateEnabled
                    }.getOrDefault(true)
                    val snapshot = OcrBatteryGate.readSnapshot(applicationContext)
                    val action = if (gateOn) OcrBatteryGate.actionFor(snapshot) else OcrBatteryAction.NORMAL
                    when {
                        action == OcrBatteryAction.NORMAL -> {
                            lastWarnPostedPercent = -1
                            runCatching { notificationManager().cancel(BATTERY_WARN_NOTIFICATION_ID) }
                        }
                        action == OcrBatteryAction.WARN_CHARGE ||
                            (action == OcrBatteryAction.STOP_AUTO_OCR && !isAutomatic) -> {
                            // Warn for both auto and manual OCR below 30%; only
                            // automatic OCR is stopped at 25%.
                            if (lastWarnPostedPercent != snapshot.percent) {
                                lastWarnPostedPercent = snapshot.percent
                                runCatching {
                                    notificationManager().notify(
                                        BATTERY_WARN_NOTIFICATION_ID,
                                        batteryWarningNotification(snapshot.percent),
                                    )
                                }
                            }
                        }
                        action == OcrBatteryAction.STOP_AUTO_OCR -> {
                            runCatching { notificationManager().cancel(BATTERY_WARN_NOTIFICATION_ID) }
                            batteryStopped.compareAndSet(false, true)
                        }
                    }
                    delay(BATTERY_CHECK_MS)
                }
            }
            val summary = pipeline.scanAll(
                onProgress = { done, t ->
                    lastProgressAt.set(System.currentTimeMillis())
                    if (done - lastNotified >= PROGRESS_STEP) {
                        lastNotified = done
                        // Notification updates are non-suspending; worker/UI progress
                        // itself is read from the DB (pending count).
                        runCatching {
                            notificationManager().notify(NOTIFICATION_ID, scanningNotification(done, t))
                        }
                    }
                },
                isCancelled = { isStopped || stalled.get() || batteryStopped.get() },
                onCooling = { lastProgressAt.set(System.currentTimeMillis()) },
            )
            watchdog.cancel()
            batteryMonitor.cancel()
            val wasStalled = stalled.get() || summary.stalled
            if (batteryStopped.get() && isAutomatic) {
                // Battery gate stopped automatic OCR: return RUNNING rows to
                // NOT_RUN, clear progress bookkeeping and prompt to charge.
                OcrRecovery.recoverStaleRows()
                Container.settings.setPendingOcrScanTotal(0)
                notificationManager().cancel(NOTIFICATION_ID)
                notificationManager().cancel(BATTERY_WARN_NOTIFICATION_ID)
                postBatteryStoppedNotification(OcrBatteryGate.readSnapshot(applicationContext).percent)
                return Result.success()
            }
            if (isStopped || wasStalled) {
                // User cancelled or the scan stalled: drop the foreground
                // notification and bookkeeping; RUNNING rows return to NOT_RUN
                // so the next scan starts from the newest pending photos.
                OcrRecovery.recoverStaleRows()
                notificationManager().cancel(NOTIFICATION_ID)
                notificationManager().cancel(BATTERY_WARN_NOTIFICATION_ID)
                if (wasStalled) {
                    notificationManager().notify(NOTIFICATION_ID, stalledNotification())
                }
                return Result.success()
            }
            Container.settings.setPendingOcrScanTotal(0)
            notificationManager().cancel(BATTERY_WARN_NOTIFICATION_ID)
            notificationManager().notify(
                NOTIFICATION_ID,
                doneNotification(summary),
            )
            // Once OCR has classified text density, chain automatic object
            // detection for the eligible low-text photos (dormant without a
            // YOLO model or eligible pending photos).
            runCatching {
                val objects = Container.objectPipeline
                if (objects.isAvailable() && objects.pendingCount() > 0) {
                    ObjectIndexWorker.enqueue(applicationContext)
                }
            }
            return Result.success(
                workDataOf(
                    KEY_DONE to summary.processed,
                    KEY_WITH_TEXT to summary.withText,
                    KEY_WATERMARK to summary.watermarkOnly,
                    KEY_FAILED to summary.failed,
                ),
            )
        } finally {
            watchdogScope.cancel()
            screens.close()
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
            .setContentTitle(applicationContext.getString(R.string.notif_scan_title))
            .setContentText("$done / $total")
            .setOngoing(true)
            .setSilent(true)
            .setProgress(total, done, false)
            .build()
    }

    private fun stalledNotification(): Notification {
        ensureChannel()
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_scan_stalled))
            .setContentText(applicationContext.getString(R.string.notif_scan_stalled_body))
            .setAutoCancel(true)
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

    private fun batteryWarningNotification(percent: Int): Notification {
        ensureBatteryChannel()
        val safePercent = percent.coerceIn(0, 100)
        return NotificationCompat.Builder(applicationContext, CHANNEL_BATTERY_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_ocr_battery_warn_title))
            .setContentText(
                applicationContext.getString(
                    R.string.notif_ocr_battery_warn_body,
                    safePercent,
                    OcrBatteryGate.WARN_PERCENT,
                    OcrBatteryGate.STOP_PERCENT,
                ),
            )
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun batteryStoppedNotification(percent: Int): Notification {
        ensureBatteryChannel()
        val safePercent = percent.coerceIn(0, 100)
        return NotificationCompat.Builder(applicationContext, CHANNEL_BATTERY_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_ocr_battery_stopped_title))
            .setContentText(
                applicationContext.getString(
                    R.string.notif_ocr_battery_stopped_body,
                    safePercent,
                ),
            )
            .setAutoCancel(true)
            .build()
    }

    private fun postBatteryStoppedNotification(percent: Int) {
        runCatching {
            notificationManager().notify(BATTERY_STOP_NOTIFICATION_ID, batteryStoppedNotification(percent))
        }
    }

    private fun ensureBatteryChannel() {
        val manager = notificationManager()
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_BATTERY_ID,
                    applicationContext.getString(R.string.notif_channel_ocr_battery),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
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
        const val BATTERY_WARN_NOTIFICATION_ID = 4721
        const val BATTERY_STOP_NOTIFICATION_ID = 4722
        const val CHANNEL_ID = "scan"
        const val CHANNEL_BATTERY_ID = "ocr-battery"
        const val KEY_DONE = "done"
        const val KEY_TOTAL = "total"
        const val KEY_WITH_TEXT = "withText"
        const val KEY_WATERMARK = "watermark"
        const val KEY_FAILED = "failed"
        const val KEY_ENGINE = "engine"
        /** Marks OCR work started by the Automatic OCR setting (cancellable by that switch). */
        const val TAG_AUTO = "auto-ocr"
        private const val PROGRESS_STEP = 5
        private const val WATCHDOG_CHECK_MS = 10_000L
        private const val BATTERY_CHECK_MS = 10_000L
        private const val STALL_TIMEOUT_MS = OcrPipeline.STALL_TIMEOUT_MS

        /**
         * Auto OCR and manual re-runs share one queue (KEEP = no duplicates).
         * [engine] overrides the default OCR engine for this pass only.
         * [auto] tags the request so turning the Automatic OCR switch off stops
         * only an automatically started scan, not a user-started OCR run.
         * Use [enqueueFresh] when restarting after a stall/cancel.
         */
        fun enqueue(context: Context, engine: OcrEngineChoice? = null, auto: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<OcrScanWorker>()
                .apply {
                    if (engine != null) setInputData(workDataOf(KEY_ENGINE to engine.key))
                    if (auto) addTag(TAG_AUTO)
                }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        /** Replace any finished/stalled work so the user can always restart a scan. */
        fun enqueueFresh(context: Context, engine: OcrEngineChoice? = null) {
            val request = OneTimeWorkRequestBuilder<OcrScanWorker>()
                .apply {
                    if (engine != null) setInputData(workDataOf(KEY_ENGINE to engine.key))
                }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }

        /**
         * Cancel the active OCR pass only when it was started by Automatic OCR.
         * Returns true when such a pass was active and cancelled; manual OCR
         * (including re-run all or Run OCR from the YOLO sheet) is left alone.
         */
        suspend fun cancelAutomaticIfActive(context: Context): Boolean = withContext(Dispatchers.IO) {
            val workManager = WorkManager.getInstance(context)
            val infos = runCatching {
                workManager.getWorkInfosForUniqueWork(UNIQUE_WORK).get()
            }.getOrDefault(emptyList())
            if (infos.any { isActiveAutomaticOcr(it.state, it.tags) }) {
                workManager.cancelUniqueWork(UNIQUE_WORK)
                true
            } else {
                false
            }
        }
    }
}

/** Active work that carries the Automatic OCR tag (queued/running/blocked). */
internal fun isActiveAutomaticOcr(state: WorkInfo.State, tags: Set<String>): Boolean =
    OcrScanWorker.TAG_AUTO in tags && state in setOf(
        WorkInfo.State.ENQUEUED,
        WorkInfo.State.RUNNING,
        WorkInfo.State.BLOCKED,
    )
