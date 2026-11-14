package com.pocketgallery.ui.scan

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pocketgallery.Container
import com.pocketgallery.ocr.OcrScanWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * OCR scan control + progress (phase 3). Progress comes from the DB's
 * pending-OCR count vs. the persisted scan total — worker death cannot
 * desync the screen, and the scan is resumable by design.
 */
class ScanViewModel(app: Application) : AndroidViewModel(app) {

    data class UiState(
        val pendingCount: Int = 0,
        val scanTotal: Long = 0,
        /** done/total derived when a scan is running; 0/0 otherwise. */
        val done: Int = 0,
        val running: Boolean = false,
    )

    private val workManager = WorkManager.getInstance(app)

    private val running = MutableStateFlow(false)

    val state: StateFlow<UiState> = combine(
        Container.db.photoDao().observePendingOcrCount(),
        Container.settings.pendingOcrScanTotal,
        workManager.getWorkInfosForUniqueWorkFlow(OcrScanWorker.UNIQUE_WORK),
        running,
    ) { pending, scanTotal, infos, _ ->
        val active = infos.any {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
        }
        val done = if (scanTotal > 0) {
            (scanTotal - pending).coerceIn(0, scanTotal).toInt()
        } else {
            0
        }
        UiState(
            pendingCount = pending,
            scanTotal = scanTotal,
            done = done,
            running = active && scanTotal > 0,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun startScan() {
        workManager.enqueueUniqueWork(
            OcrScanWorker.UNIQUE_WORK,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<OcrScanWorker>().build(),
        )
    }

    fun cancelScan() {
        workManager.cancelUniqueWork(OcrScanWorker.UNIQUE_WORK)
        viewModelScope.launch {
            Container.settings.setPendingOcrScanTotal(0)
        }
    }
}
