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
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.gallery.CompressEstimate
import com.pocketgallery.ui.gallery.CompressEstimator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/** Compress hub state: candidate photos, the text threshold and batch slices. */
data class CompressHubState(
    val targetKb: Int,
    val candidates: List<PhotoEntity>,
    /** Text-heavy subset offered by default; empty when OCR hasn't found text. */
    val recommended: List<PhotoEntity> = emptyList(),
    /** Minimum recognized characters for the recommended batch. */
    val minChars: Int = CompressCandidates.DEFAULT_MIN_CHARS,
    /** Eligible photos grouped by capture month, newest first. */
    val months: List<CompressGroup> = emptyList(),
    /** Eligible photos grouped by folder (bucket + relative path). */
    val folders: List<CompressGroup> = emptyList(),
)

class CompressViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Container.repository

    /**
     * [cancelling] is true after Cancel was tapped while the workers are still
     * stopping; the card stays visible until the batch coroutine finishes so a
     * new run cannot overlap the old one.
     */
    data class Progress(val done: Int, val total: Int, val cancelling: Boolean = false)
    data class Message(val res: Int, val args: List<Any> = emptyList())

    /** Every library photo, observed with the same pricing rules as selection. */
    val photos: StateFlow<List<PhotoEntity>> =
        repo.observeGallery()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val ocrStats: Flow<Map<Long, TextStats>> =
        Container.db.ocrLineDao().observeStats().map { rows ->
            rows.associate { it.photoId to TextStats(it.lineCount, it.charCount) }
        }

    val state: StateFlow<CompressHubState> = combine(
        photos,
        repo.settings.compression,
        ocrStats,
    ) { list, compression, stats ->
        val eligible = CompressCandidates.eligible(list, compression.targetKb)
        CompressHubState(
            targetKb = compression.targetKb,
            candidates = eligible,
            recommended = CompressCandidates.recommended(
                list,
                compression.targetKb,
                stats,
                compression.minChars,
            ),
            minChars = compression.minChars,
            months = CompressGroups.byMonth(eligible),
            folders = CompressGroups.byFolder(eligible),
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        CompressHubState(100, emptyList()),
    )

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
    /** The batch the estimate dialog refers to (any chosen slice). */
    private var confirmBatchIds: List<Long> = emptyList()
    private var job: Job? = null

    /** True while a batch is running (or its workers are still stopping). */
    val running: Boolean get() = job?.isActive == true

    /** Default action: only photos reaching the character threshold. */
    fun requestCompressRecommended() {
        requestCompressIds(state.value.recommended.map { it.id })
    }

    fun requestCompressAll() {
        requestCompressIds(state.value.candidates.map { it.id })
    }

    /** Compress one month's eligible photos. */
    fun requestCompressMonth(key: String) {
        val group = state.value.months.firstOrNull { it.key == key } ?: return
        requestCompressIds(group.photos.map { it.id })
    }

    /** Compress one folder's eligible photos. */
    fun requestCompressFolder(key: String) {
        val group = state.value.folders.firstOrNull { it.key == key } ?: return
        requestCompressIds(group.photos.map { it.id })
    }

    /** Persist the minimum recognized-character threshold for the default batch. */
    fun setMinChars(chars: Int) {
        viewModelScope.launch { repo.settings.setCompressionMinChars(chars) }
    }

    private fun requestCompressIds(ids: List<Long>) {
        val images = state.value.candidates.filter { it.id in ids }
        if (images.isEmpty()) {
            messageState.value = Message(R.string.compress_nothing_eligible)
            return
        }
        confirmBatchIds = images.map { it.id }
        confirmState.value = CompressEstimator.of(images, state.value.targetKb)
    }

    fun cancelConfirm() {
        confirmState.value = null
        confirmBatchIds = emptyList()
    }

    /** User confirmed the estimate → ask for one system write consent. */
    fun confirmCompress() {
        val ids = confirmBatchIds.ifEmpty { state.value.candidates.map { it.id } }
        confirmState.value = null
        confirmBatchIds = emptyList()
        if (ids.isEmpty() || running) return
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
                listOf<Any>(Format.count(removed), Format.bytes(before.bytes)),
            )
        }
    }

    fun consumeMessage() {
        messageState.value = null
    }

    private fun start(ids: List<Long>) {
        if (job?.isActive == true) return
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
                    onProgress = { done, total ->
                        progressState.value = Progress(
                            done = done,
                            total = total,
                            cancelling = progressState.value?.cancelling == true,
                        )
                    },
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
                        listOf(Format.count(ok.get()), Format.count(failed.get())),
                    )
                }
            } catch (e: CancellationException) {
                val done = ok.get()
                messageState.value = if (done > 0) {
                    Message(
                        R.string.selection_compress_cancelled_count,
                        listOf(Format.count(done)),
                    )
                } else {
                    Message(R.string.selection_compress_cancelled)
                }
                throw e
            } finally {
                // Only clear the handle if it is still this job: cancel no
                // longer nulls it early, so a new batch cannot overlap workers
                // that are still unwinding.
                if (job === currentCoroutineContext()[Job]) {
                    progressState.value = null
                    job = null
                }
            }
        }
    }

    /**
     * Cancel the running batch. The compressor checks cancellation between
     * every heavy stage, so workers stop promptly; the progress card switches
     * to "Stopping…" and clears once they have actually stopped.
     */
    fun cancelCompression() {
        val current = job ?: return
        progressState.value = progressState.value?.copy(cancelling = true)
        current.cancel()
    }
}
