package com.pocketgallery.ui.compress

import android.app.ActivityManager
import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.compress.CompressionMath
import com.pocketgallery.data.compress.CompressHubSummary
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.WriteRequests
import com.pocketgallery.data.ocr.ParallelBatch
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.ManageMediaPolicy
import com.pocketgallery.ui.common.WriteAccessPlan
import com.pocketgallery.ui.gallery.CompressEstimate
import com.pocketgallery.ui.gallery.CompressEstimator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

/** Compress hub state: candidate photos, the combined filter and matching batch. */
data class CompressHubState(
    val targetKb: Int = 100,
    val candidates: List<PhotoEntity> = emptyList(),
    /** Minimum recognized characters persisted for the recommended default. */
    val minChars: Int = CompressCandidates.DEFAULT_MIN_CHARS,
    /** Eligible photos grouped by capture month, newest first. */
    val months: List<CompressGroup> = emptyList(),
    /** Eligible photos grouped by folder (bucket + relative path). */
    val folders: List<CompressGroup> = emptyList(),
    /** Effective combined conditions (defaults to the recommended text threshold). */
    val filter: CompressFilter = CompressFilter(minChars = CompressCandidates.DEFAULT_MIN_CHARS),
    /** Eligible photos matching every active condition, in gallery order. */
    val matched: List<PhotoEntity> = emptyList(),
    /** True once the first dynamic candidate/matching result has arrived. */
    val loaded: Boolean = false,
    /** True while a newer dynamic result is being calculated off the main thread. */
    val refreshing: Boolean = true,
)

private data class CompressHubInput(
    val photos: List<PhotoEntity>,
    val targetKb: Int,
    val minChars: Int,
    val stats: Map<Long, TextStats>,
    val requested: CompressFilter?,
    val zone: ZoneId,
)

private sealed interface CompressHubUpdate {
    data class Refreshing(
        val targetKb: Int,
        val minChars: Int,
        val filter: CompressFilter,
    ) : CompressHubUpdate

    data class Ready(
        val targetKb: Int,
        val minChars: Int,
        val result: CompressHubResult,
    ) : CompressHubUpdate
}

private fun reduceHub(previous: CompressHubState, update: CompressHubUpdate): CompressHubState =
    when (update) {
        is CompressHubUpdate.Refreshing -> previous.copy(
            targetKb = update.targetKb,
            minChars = update.minChars,
            filter = update.filter,
            refreshing = true,
        )
        is CompressHubUpdate.Ready -> previous.copy(
            targetKb = update.targetKb,
            minChars = update.minChars,
            candidates = update.result.candidates,
            months = update.result.months,
            folders = update.result.folders,
            filter = update.result.filter,
            matched = update.result.matched,
            loaded = true,
            refreshing = false,
        )
    }

class CompressViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = Container.repository

    /**
     * [cancelling] is true after Cancel was tapped while the workers are still
     * stopping; the card stays visible until the batch coroutine finishes so a
     * new run cannot overlap the old one.
     */
    data class Progress(val done: Int, val total: Int, val cancelling: Boolean = false)
    data class Message(val res: Int, val args: List<Any> = emptyList())

    /** Every library photo; null until Room's first real gallery emission. */
    val photos: StateFlow<List<PhotoEntity>?> =
        repo.observeGallery()
            .map<List<PhotoEntity>, List<PhotoEntity>?> { it }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val ocrStats: Flow<Map<Long, TextStats>> =
        Container.db.ocrLineDao().observeStats().map { rows ->
            rows.associate { it.photoId to TextStats(it.lineCount, it.charCount) }
        }

    /** Null follows the persisted recommended threshold; set once customized. */
    private val filterState = MutableStateFlow<CompressFilter?>(null)

    /** Incremented by [refresh] to force a fresh candidate/match calculation. */
    private val refreshTick = MutableStateFlow(0)

    /** Last calculated default-batch summary, available on the first frame. */
    val cachedSummary: StateFlow<CompressHubSummary?> =
        repo.settings.compressHubSummary.stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            null,
        )

    /**
     * Static settings (target size, default text threshold) and filter edits
     * update the visible state immediately; the expensive candidate/group/match
     * calculation runs on [Dispatchers.Default] and keeps the previous result
     * visible with `refreshing = true` until the new one lands. That makes
     * recomputes feel stable instead of flashing empty/loading states.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<CompressHubState> = combine(
        photos,
        repo.settings.compression,
        ocrStats,
        filterState,
        refreshTick,
    ) { list, compression, stats, requested, _ ->
        if (list == null) {
            null
        } else {
            CompressHubInput(
                photos = list,
                targetKb = compression.targetKb,
                minChars = compression.minChars,
                stats = stats,
                requested = requested,
                zone = ZoneId.systemDefault(),
            )
        }
    }
        .filterNotNull()
        .transformLatest { input ->
            val requestedFilter = input.requested
                ?: CompressFilter(minChars = input.minChars)
            emit(
                CompressHubUpdate.Refreshing(
                    targetKb = input.targetKb,
                    minChars = input.minChars,
                    filter = requestedFilter,
                ),
            )
            val result = withContext(Dispatchers.Default) {
                CompressHubCalc.compute(
                    photos = input.photos,
                    targetKb = input.targetKb,
                    minChars = input.minChars,
                    stats = input.stats,
                    requested = input.requested,
                    zone = input.zone,
                )
            }
            emit(
                CompressHubUpdate.Ready(
                    targetKb = input.targetKb,
                    minChars = input.minChars,
                    result = result,
                ),
            )
        }
        .flowOn(Dispatchers.Default)
        .runningFold(CompressHubState(), ::reduceHub)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            CompressHubState(),
        )

    init {
        // Persist the default-batch summary so the next page open shows real
        // figures immediately while the fresh calculation runs in the background.
        viewModelScope.launch {
            var lastKey: List<Any>? = null
            state.collect { s ->
                if (s.filter != CompressFilter(minChars = s.minChars)) return@collect
                val matchedBytes = s.matched.sumOf { it.sizeBytes }
                val key = listOf(s.targetKb, s.minChars, s.candidates.size, s.matched.size, matchedBytes)
                if (key == lastKey) return@collect
                lastKey = key
                repo.settings.setCompressHubSummary(
                    CompressHubSummary(
                        targetKb = s.targetKb,
                        minChars = s.minChars,
                        candidateCount = s.candidates.size,
                        matchedCount = s.matched.size,
                        matchedBytes = matchedBytes,
                        calculatedAtMs = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private val confirmState = MutableStateFlow<CompressEstimate?>(null)
    val confirm: StateFlow<CompressEstimate?> = confirmState

    /** True while the chosen batch's estimate is being calculated off-main. */
    private val estimateLoadingState = MutableStateFlow(false)
    val estimateLoading: StateFlow<Boolean> = estimateLoadingState
    private var estimateJob: Job? = null

    /** Backup originals kept in the system album; null until the first query lands. */
    val originals: StateFlow<OriginalsSummary?> = repo.observeOriginalsSummary()
        .map<OriginalsSummary, OriginalsSummary?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val removeConfirmState = MutableStateFlow(false)
    val removeConfirm: StateFlow<Boolean> = removeConfirmState

    private val progressState = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = progressState

    /** Number of photos compressed by the last finished batch; null when idle/none. */
    private val finishedState = MutableStateFlow<Int?>(null)
    val finished: StateFlow<Int?> = finishedState

    private val messageState = MutableStateFlow<Message?>(null)
    val message: StateFlow<Message?> = messageState

    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> = pendingWrite
    /** Remaining id chunks; each PendingIntent is created only when its turn starts. */
    private val pendingWriteChunks = ArrayDeque<List<Long>>()
    private var pendingIds: List<Long> = emptyList()
    /** True → ask the user to grant All-files-access once instead of chunk dialogs. */
    private val allFilesConfirmState = MutableStateFlow(false)
    val allFilesConfirm: StateFlow<Boolean> = allFilesConfirmState
    /** > 0 → dialog offers per-batch consent for that many batches as an explicit choice. */
    private val allFilesFallbackBatchesState = MutableStateFlow(0)
    val allFilesFallbackBatches: StateFlow<Int> = allFilesFallbackBatchesState
    /** One-shot: the screen opens All-files-access system settings. */
    private val allFilesSettingsState = MutableStateFlow(false)
    val allFilesSettingsRequest: StateFlow<Boolean> = allFilesSettingsState
    /** True once this VM already offered the All-files-access settings trip. */
    private var allFilesPrompted = false
    /** True while the app is backgrounded at the All-files-access settings page. */
    private var awaitingAllFilesReturn = false
    /** The batch the estimate dialog refers to (any chosen slice). */
    private var confirmBatchIds: List<Long> = emptyList()
    private var job: Job? = null

    /** True while a batch is running (or its workers are still stopping). */
    val running: Boolean get() = job?.isActive == true

    /** Force a fresh candidate/match calculation from the last shown figures. */
    fun refresh() {
        refreshTick.value += 1
    }

    /** Compress every eligible photo matching the current combined filter. */
    fun requestCompressMatched() {
        requestCompressIds(state.value.matched.map { it.id })
    }

    /** Compress every eligible photo, ignoring the conditions. */
    fun requestCompressAll() {
        requestCompressIds(state.value.candidates.map { it.id })
    }

    /** Select a recognized-character threshold; null means any text amount. */
    fun setCharsFilter(chars: Int?) {
        updateFilter { it.copy(minChars = chars) }
        if (chars != null) {
            viewModelScope.launch { repo.settings.setCompressionMinChars(chars) }
        }
    }

    fun toggleMonthFilter(key: String) {
        updateFilter { it.toggleMonth(key) }
    }

    fun setMonthFilter(keys: Set<String>) {
        updateFilter { it.copy(months = keys) }
    }

    fun clearMonthFilter() {
        updateFilter { it.copy(months = emptySet()) }
    }

    fun toggleFolderFilter(key: String) {
        updateFilter { it.toggleFolder(key) }
    }

    fun setFolderFilter(keys: Set<String>) {
        updateFilter { it.copy(folders = keys) }
    }

    fun clearFolderFilter() {
        updateFilter { it.copy(folders = emptySet()) }
    }

    /** Restore the recommended default: persisted text threshold, all months/folders. */
    fun resetFilter() {
        filterState.value = null
    }

    private fun updateFilter(transform: (CompressFilter) -> CompressFilter) {
        // Start from the pruned effective filter so stale keys from photos that
        // disappeared after a run never leak into the next selection.
        filterState.value = transform(state.value.filter)
    }

    /**
     * Shows a progress state first and computes the estimate off-main, so a
     * large chosen batch never blocks the UI thread before the dialog opens.
     */
    private fun requestCompressIds(ids: List<Long>) {
        estimateJob?.cancel()
        if (ids.isEmpty()) {
            messageState.value = Message(R.string.compress_nothing_eligible)
            return
        }
        confirmState.value = null
        val idSet = ids.toHashSet()
        val candidates = state.value.candidates
        val targetKb = state.value.targetKb
        estimateLoadingState.value = true
        estimateJob = viewModelScope.launch {
            try {
                val (batchIds, estimate) = withContext(Dispatchers.Default) {
                    CompressHubCalc.estimateBatch(candidates, idSet, targetKb)
                }
                confirmBatchIds = batchIds
                estimateLoadingState.value = false
                if (estimate.count == 0) {
                    messageState.value = Message(R.string.compress_nothing_eligible)
                    return@launch
                }
                confirmState.value = estimate
            } finally {
                if (estimateJob === currentCoroutineContext()[Job]) {
                    estimateLoadingState.value = false
                    estimateJob = null
                }
            }
        }
    }

    fun cancelEstimate() {
        estimateJob?.cancel()
        estimateJob = null
        estimateLoadingState.value = false
        confirmState.value = null
        confirmBatchIds = emptyList()
    }

    fun cancelConfirm() {
        cancelEstimate()
    }

    /**
     * User confirmed the estimate → route write access: write directly when a
     * real `rw` probe passes, otherwise offer the one-time MANAGE_MEDIA grant,
     * otherwise chunked system write consent (max 1000 URIs per chunk).
     */
    fun confirmCompress() {
        val ids = confirmBatchIds.ifEmpty { state.value.candidates.map { it.id } }
        confirmState.value = null
        confirmBatchIds = emptyList()
        if (ids.isEmpty() || running) return
        pendingIds = ids
        routeWriteAccess()
    }

    /** Probes a small sample, then starts the batch the cheapest way possible. */
    private fun routeWriteAccess() {
        val ids = pendingIds
        if (ids.isEmpty() || running) return
        viewModelScope.launch {
            val writable = probeSampleWritable(ids)
            when (ManageMediaPolicy.planWriteAccess(writable, allFilesPrompted)) {
                WriteAccessPlan.DIRECT -> {
                    pendingIds = emptyList()
                    start(ids)
                }
                WriteAccessPlan.GRANT_ALL_FILES -> {
                    allFilesFallbackBatchesState.value = 0
                    allFilesConfirmState.value = true
                }
                WriteAccessPlan.OFFER_CHUNKED_CONSENT -> {
                    allFilesFallbackBatchesState.value = WriteRequests.chunks(ids).size
                    allFilesConfirmState.value = true
                }
            }
        }
    }

    /** Sample probe: real `rw` opens beat MANAGE_MEDIA appops, which MIUI can misreport. */
    private suspend fun probeSampleWritable(ids: List<Long>): Boolean {
        val sample = repo.photos(ids).asSequence()
            .filterNot { it.isVideo }
            .take(WriteRequests.WRITE_PROBE_SAMPLE)
            .toList()
        return sample.isNotEmpty() && sample.all { Container.compressor.canWrite(it) }
    }

    /** Result of the one-time All-files-access dialog. */
    fun onAllFilesDialogResult(grant: Boolean) {
        allFilesConfirmState.value = false
        allFilesFallbackBatchesState.value = 0
        if (!grant) {
            pendingIds = emptyList()
            return
        }
        allFilesPrompted = true
        awaitingAllFilesReturn = true
        allFilesSettingsState.value = true
    }

    /** User explicitly picked per-batch system confirmation instead of All files access. */
    fun onAllFilesUseChunks() {
        allFilesConfirmState.value = false
        allFilesFallbackBatchesState.value = 0
        if (pendingIds.isEmpty() || running) return
        pendingWriteChunks.clear()
        pendingWriteChunks.addAll(WriteRequests.chunks(pendingIds))
        launchNextWriteChunk()
    }

    fun consumeAllFilesSettingsRequest() {
        allFilesSettingsState.value = false
    }

    /** Back from All-files settings: re-probe; writable → direct write, else offer choice. */
    fun onWriteAccessResume() {
        if (!awaitingAllFilesReturn || running) return
        awaitingAllFilesReturn = false
        routeWriteAccess()
    }

    /** Creates only the next chunk's PendingIntent — never pre-builds siblings. */
    private fun launchNextWriteChunk() {
        val chunk = pendingWriteChunks.removeFirstOrNull() ?: return
        viewModelScope.launch {
            try {
                pendingWrite.value = repo.prepareWrite(chunk)
            } catch (e: CancellationException) {
                clearPendingWrite()
                throw e
            } catch (e: Exception) {
                clearPendingWrite()
                messageState.value = Message(
                    R.string.selection_write_failed,
                    listOf<Any>(e.message ?: "?"),
                )
            }
        }
    }

    fun onWriteRequestResult(granted: Boolean) {
        pendingWrite.value = null
        if (!granted) {
            val hadPending = pendingIds.isNotEmpty()
            clearPendingWrite()
            if (hadPending) {
                messageState.value = Message(R.string.selection_write_denied)
            }
            return
        }
        if (pendingWriteChunks.isNotEmpty()) {
            launchNextWriteChunk()
            return
        }
        val ids = pendingIds
        pendingIds = emptyList()
        if (ids.isNotEmpty()) start(ids)
    }

    private fun clearPendingWrite() {
        pendingIds = emptyList()
        pendingWriteChunks.clear()
        pendingWrite.value = null
    }

    fun requestRemoveOriginals() {
        if ((originals.value?.count ?: 0) > 0) removeConfirmState.value = true
    }

    fun cancelRemoveOriginals() {
        removeConfirmState.value = false
    }

    /** One explicitly confirmed removal: deletes only backup originals; compressed photos stay. */
    fun confirmRemoveOriginals() {
        removeConfirmState.value = false
        val before = originals.value ?: OriginalsSummary()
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
                    thermal = Container.thermal,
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
