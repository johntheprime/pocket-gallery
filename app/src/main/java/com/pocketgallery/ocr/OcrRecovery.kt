package com.pocketgallery.ocr

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pocketgallery.Container
import com.pocketgallery.data.model.OcrStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Recovers from process death or a killed worker: a photo left in RUNNING and
 * a stale pending-scan total must never leave the OCR UI stuck forever.
 */
object OcrRecovery {

    /** Called on app startup: only clears stale state when no scan is active. */
    suspend fun recoverIfIdle(context: Context) = withContext(Dispatchers.IO) {
        val infos = runCatching {
            WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(OcrScanWorker.UNIQUE_WORK)
                .get()
        }.getOrNull()
        val active = infos?.any {
            it.state == WorkInfo.State.RUNNING ||
                it.state == WorkInfo.State.ENQUEUED ||
                it.state == WorkInfo.State.BLOCKED
        } == true
        if (!active) {
            recoverStaleRows()
            // Once per app cold start, give previously failed photos another
            // chance; a running scan itself never retries FAILED rows, so
            // permanently bad images cannot loop the status strip forever.
            if (!requeuedFailedThisProcess) {
                requeuedFailedThisProcess = true
                withContext(Dispatchers.IO) {
                    runCatching { Container.db.photoDao().requeueFailedOcr() }
                }
            }
        }
    }

    @Volatile
    private var requeuedFailedThisProcess: Boolean = false

    /** Reset in-flight rows and scan bookkeeping after a stalled/aborted pass. */
    suspend fun recoverStaleRows() = withContext(Dispatchers.IO) {
        val dao = Container.db.photoDao()
        for (chunk in dao.runningOcrIds().chunked(900)) {
            dao.setOcrStatus(chunk, OcrStatus.NOT_RUN.name)
        }
        Container.settings.setPendingOcrScanTotal(0)
        OcrScreenKeeper.reset()
    }
}
