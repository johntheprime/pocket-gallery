package com.pocketgallery.ui.compress

import android.app.ActivityManager
import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.compress.CompressionMath
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.ocr.ParallelBatch
import com.pocketgallery.ui.gallery.CompressEstimate
import com.pocketgallery.ui.gallery.CompressEstimator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** Compress hub state: candidate photos and the current per-photo target. */
data class CompressHubState(
    val targetKb: Int,
    val candidates: List<PhotoEntity>,
)

class CompressViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Container.repository

    data class Progress(val done: Int, val total: Int)
    data class Message(val res: Int, val args: List<Any> = emptyList())

    private val targetKb = repo.settings.compression
        .map { it.targetKb }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 100)

    /** Every library photo, observed with the same pricing rules as selection. */
    val photos: StateFlow<List<PhotoEntity>> =
        repo.observeGallery()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<CompressHubState> = combine(photos, targetKb) { list, target ->
        CompressHubState(
            targetKb = target,
            candidates = list.filterNot { it.isVideo }
                .filter { it.compressedAtMs == null && it.sizeBytes > target * 1024L },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CompressHubState(100, emptyList()))

    private val confirmState = MutableStateFlow<CompressEstimate?>(null)
    val confirm: StateFlow<CompressEstimate?> = confirmState

    /** Backup originals kept in the system album; drives the Originals card. */
    val originals: StateFlow<OriginalsSummary> = repo.observeOriginalsSummary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OriginalsSummary())

    private val releaseConfirmState = MutableStateFlow(false)
    val releaseConfirm: StateFlow<Boolean> = releaseConfirmState

    private val progressState = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = progressState

    /** Number of photos compressed by the last finished batch; null when idle/none. */
    private val finishedState = MutableStateFlow<Int?>(null)
    val finished: StateFlow<Int?> = finishedState

    private val messageState = MutableStateFlow<Message?>(null)
    val message: StateFlow<Message?> = messageState

    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> = pendingWrite
    private var pendingIds: List<Long> = emptyList()
    private var job: Job? = null

    fun requestCompressAll() {
        val candidates = state.value.candidates
        if (candidates.isEmpty()) return
        confirmState.value = CompressEstimator.of(candidates, state.value.targetKb)
    }

    fun cancelConfirm() {
        confirmState.value = null
    }

    /** User confirmed the estimate → ask for one system write consent. */
    fun confirmCompress() {
        val ids = state.value.candidates.map { it.id }
        confirmState.value = null
        if (ids.isEmpty()) return
        pendingIds = ids
        viewModelScope.launch {
            try {
                pendingWrite.value = repo.prepareWrite(ids)
            } catch (e: Exception) {
                pendingIds = emptyList()
                messageState.value = Message(R.string.selection_write_denied)
            }
        }
    }

    fun onWriteRequestResult(granted: Boolean) {
        pendingWrite.value = null
        val ids = pendingIds
        pendingIds = emptyList()
        if (ids.isEmpty()) return
        if (!granted) {
            messageState.value = Message(R.string.selection_write_denied)
            return
        }
        start(ids)
    }

    fun requestReleaseOriginals() {
        if (originals.value.count > 0) releaseConfirmState.value = true
    }

    fun cancelReleaseOriginals() {
        releaseConfirmState.value = false
    }

    /** One explicitly confirmed release: deletes only backup originals; compressed photos stay. */
    fun confirmReleaseOriginals() {
        releaseConfirmState.value = false
        val before = originals.value
        viewModelScope.launch {
            val removed = Container.originals.discardAll()
            messageState.value = Message(
                R.string.compress_release_done,
                listOf<Any>(removed, formatBytes(before.bytes)),
            )
        }
    }

    fun consumeMessage() {
        messageState.value = null
    }

    private fun formatBytes(bytes: Long): String {
        val kb = bytes / 1024
        return if (kb >= 1024) String.format("%.1f MB", kb / 1024.0) else "$kb KB"
    }

    private fun start(ids: List<Long>) {
        finishedState.value = null
        job = viewModelScope.launch {
            val ok = AtomicInteger(0)
            val failed = AtomicInteger(0)
            val target = repo.settings.compression.first().targetKb
            val images = repo.photos(ids).filterNot { it.isVideo }
            progressState.value = Progress(0, images.size)
            val manager = getApplication<Application>().getSystemService(ActivityManager::class.java)
            val workers = CompressionMath.parallelWorkers(
                cores = Runtime.getRuntime().availableProcessors(),
                lowRam = manager?.isLowRamDevice == true,
            )
            try {
                ParallelBatch.forEach(
                    items = images,
                    workers = workers,
                    dispatcher = Dispatchers.Default,
                    onProgress = { done, total -> progressState.value = Progress(done, total) },
                ) { _, photo ->
                    try {
                        Container.compressor.compress(photo, target)
                        ok.incrementAndGet()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed.incrementAndGet()
                    }
                }
                finishedState.value = ok.get()
                if (failed.get() > 0) {
                    messageState.value = Message(
                        R.string.selection_compress_done,
                        listOf(ok.get(), failed.get()),
                    )
                }
            } catch (e: CancellationException) {
                messageState.value = Message(R.string.selection_compress_cancelled)
                throw e
            } finally {
                if (job === coroutineContext[Job]) {
                    progressState.value = null
                    job = null
                }
            }
        }
    }

    fun cancelCompression() {
        job?.cancel()
        job = null
        progressState.value = null
    }
}
