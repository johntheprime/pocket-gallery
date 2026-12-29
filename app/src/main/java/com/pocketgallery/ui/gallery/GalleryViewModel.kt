package com.pocketgallery.ui.gallery

import android.app.ActivityManager
import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.compress.CompressionMath
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.media.WriteRequests
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.ocr.BatchLoop
import com.pocketgallery.data.ocr.OcrBatteryGate
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.ParallelBatch
import com.pocketgallery.data.settings.GridDensity
import com.pocketgallery.detection.ObjectIndexWorker
import com.pocketgallery.embedding.EmbeddingIndexWorker
import com.pocketgallery.embedding.isEmbeddingWorkRunning
import com.pocketgallery.ocr.OcrScanWorker
import com.pocketgallery.ui.common.Format
import com.pocketgallery.ui.common.ManageMediaPolicy
import com.pocketgallery.ui.common.WriteAccessPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Gallery grid + selection + sync. Archive, selection-only filtering and the
 * library-level Rules action are gone: the grid shows every library photo and
 * selection offers Compress / OCR / Share / Export only.
 */
class GalleryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository

    data class UiState(
        val selection: Set<Long> = emptySet(),
        /** Selection mode can be entered with zero photos selected. */
        val selectMode: Boolean = false,
        val syncing: Boolean = false,
        /** Snackbar text (already resolved to a resource string id). */
        val message: Int? = null,
        val messageArgs: List<Any> = emptyList(),
        val token: Int = 0, // bump so identical messages retrigger the snackbar
    )

    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val selectMode = MutableStateFlow(false)
    private val syncing = MutableStateFlow(false)
    private val message = MutableStateFlow<Pair<Int, List<Any>>?>(null)
    private val token = MutableStateFlow(0)

    /** Non-null → the UI launches the MediaStore write-consent dialog. */
    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> = pendingWrite
    private var pendingCompressIds: List<Long> = emptyList()
    /** Remaining id chunks; each PendingIntent is created only when its turn starts. */
    private val pendingWriteChunks = ArrayDeque<List<Long>>()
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

    /** Non-null → show the compress estimate confirmation. */
    private val pendingCompress = MutableStateFlow<CompressEstimate?>(null)
    val compressEstimate: StateFlow<CompressEstimate?> = pendingCompress

    /** Set while a batch compression runs, so the strip can show progress. */
    data class CompressProgress(val done: Int, val total: Int)
    private val compressProgressState = MutableStateFlow<CompressProgress?>(null)
    val compressProgress: StateFlow<CompressProgress?> = compressProgressState
    private var compressJob: Job? = null

    /**
     * Whether the compress estimate dialog should offer the one-time
     * "modify media" grant.
     */
    private val needsWriteGrantState = MutableStateFlow(false)
    val needsWriteGrant: StateFlow<Boolean> = needsWriteGrantState

    /**
     * Null until the first Room emission arrives. Keeping the loading state
     * distinct from a genuinely empty library prevents the gallery-empty hint
     * from flashing during app startup.
     */
    val photos: StateFlow<List<PhotoEntity>?> =
        repo.observeGallery()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Persisted grid density (3/4/8 columns). */
    val gridColumns: StateFlow<Int> = repo.settings.gridColumns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridDensity.LEVELS.first())

    /** Whether a stationary long press starts photo selection. */
    val longPressSelect: StateFlow<Boolean> = repo.settings.longPressSelect
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** Whether the selection bar shows the drag-direction hint. */
    val selectionDragHintEnabled: StateFlow<Boolean> = repo.settings.selectionDragHintEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /** Persisted default engine; prefilled in the manual OCR chooser. */
    val defaultOcrEngine: StateFlow<OcrEngineChoice> = repo.settings.ocrEngine
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OcrEngineChoice.DEFAULT)

    private val workManager = WorkManager.getInstance(app)

    data class TaskProgress(val done: Int, val total: Int)

    /** Non-null while the automatic OCR batch is running. */
    val ocrProgress: StateFlow<TaskProgress?> = combine(
        repo.observePendingOcrCount(),
        repo.settings.pendingOcrScanTotal,
        workManager.getWorkInfosForUniqueWorkFlow(OcrScanWorker.UNIQUE_WORK),
    ) { pending, scanTotal, infos ->
        val active = infos.any {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
        }
        if (active && scanTotal > 0) {
            val total = scanTotal.toInt()
            TaskProgress((total - pending).coerceIn(0, total), total)
        } else {
            null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Non-null while semantic embedding indexing is running. */
    val embedProgress: StateFlow<TaskProgress?> = combine(
        repo.observePendingEmbeddingCount(),
        repo.settings.pendingEmbedScanTotal,
        workManager.getWorkInfosForUniqueWorkFlow(EmbeddingIndexWorker.UNIQUE_WORK),
    ) { pending, scanTotal, infos ->
        // Only RUNNING is real progress; ENQUEUED may be a stale request parked
        // in WorkManager retry backoff with a leftover scan total from a killed
        // process, which used to leave a frozen semantic-index strip.
        val active = infos.any { isEmbeddingWorkRunning(it.state) }
        if (active && scanTotal > 0) {
            val total = scanTotal.toInt()
            TaskProgress((total - pending).coerceIn(0, total), total)
        } else {
            null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Detector version cached for the object-progress query; refreshed on resume/sync. */
    private val objectModelVersion = MutableStateFlow<String?>(null)

    fun refreshObjectModel() {
        viewModelScope.launch {
            // Never touch model files before the first gallery snapshot is on screen.
            if (photos.value == null) photos.filterNotNull().first()
            val version = withContext(Dispatchers.IO) {
                runCatching { Container.objectPipeline.modelVersion }.getOrNull()
            }
            objectModelVersion.value = version
        }
    }

    /** Non-null while object detection is running (progress mirrors OCR/semantic). */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val autoObjectProgress = combine(
        objectModelVersion,
        repo.settings.pendingObjectScanTotal,
        workManager.getWorkInfosForUniqueWorkFlow(ObjectIndexWorker.UNIQUE_WORK),
    ) { version, scanTotal, infos ->
        val active = infos.any {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
        }
        if (active && version != null && scanTotal > 0) {
            version to scanTotal.toInt()
        } else {
            null
        }
    }.flatMapLatest { seed ->
        if (seed == null) {
            flowOf<TaskProgress?>(null)
        } else {
            repo.observePendingObjectCount(seed.first).map { pending ->
                val total = seed.second
                TaskProgress((total - pending).coerceIn(0, total), total)
            }
        }
    }

    /** Manual selection object scan progress (runs in addition to background work). */
    private val manualObjectProgress = MutableStateFlow<TaskProgress?>(null)
    private var manualObjectJob: Job? = null

    /** Combined object-detection progress: worker scan + manual selection scan. */
    val objectProgress: StateFlow<TaskProgress?> = combine(
        autoObjectProgress,
        manualObjectProgress,
    ) { auto, manual ->
        when {
            auto == null -> manual
            manual == null -> auto
            else -> TaskProgress(auto.done + manual.done, auto.total + manual.total)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Auto OCR starts after indexing; cancelling it does not restart this session. */
    private var autoOcrCancelled = false
    private var autoEmbedCancelled = false
    private var autoObjectCancelled = false

    init {
        observeAutoOcrSetting()
        // Let the first Room gallery emission win the startup window; model
        // file checks and indexing triggers run afterwards off the main thread.
        viewModelScope.launch {
            photos.filterNotNull().first()
            refreshObjectModel()
            maybeStartAutoOcr()
            maybeStartAutoEmbedIndex()
            maybeStartAutoObjectIndex()
        }
    }

    /** Re-enabling Automatic OCR clears a prior status-strip cancel for this session. */
    private fun observeAutoOcrSetting() {
        viewModelScope.launch {
            repo.settings.automation
                .map { it.autoOcr }
                .distinctUntilChanged()
                .collect { enabled ->
                    if (enabled) autoOcrCancelled = false
                }
        }
    }

    private fun maybeStartAutoOcr() {
        if (autoOcrCancelled) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val automation = repo.settings.automation.first()
                if (automation.autoOcr && repo.pendingOcrCount() > 0) {
                    val battery = OcrBatteryGate.readSnapshot(getApplication())
                    if (!OcrBatteryGate.blocksAutoStart(battery, automation.ocrBatteryGateEnabled)) {
                        OcrScanWorker.enqueue(getApplication(), auto = true)
                    }
                }
            }
        }
    }

    private fun maybeStartAutoEmbedIndex() {
        if (autoEmbedCancelled) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val automation = repo.settings.automation.first()
                    Container.embeddingPipeline.ensureIndexFingerprint()
                    if (automation.autoEmbedIndex && Container.embeddingPipeline.isAvailable() && Container.embeddingPipeline.pendingCount() > 0) {
                        EmbeddingIndexWorker.enqueue(getApplication())
                    }
                }
            }
        }
    }

    /**
     * Detect objects in the background when the user installed a YOLO model.
     * Automatic detection waits until every photo has finished OCR (including
     * no-text photos, which finish as WATERMARK_ONLY); OcrScanWorker queues
     * the object pass once an OCR run completes, and the Settings sheet shows
     * a Run OCR action for the remaining photos.
     */
    private fun maybeStartAutoObjectIndex() {
        if (autoObjectCancelled) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    val pipeline = Container.objectPipeline
                    val version = pipeline.modelVersion
                    objectModelVersion.value = version
                    if (!pipeline.isAvailable()) return@runCatching
                    val eligibility = repo.objectEligibility()
                    if (eligibility.needsOcr == 0 && pipeline.pendingCount() > 0) {
                        ObjectIndexWorker.enqueue(getApplication())
                    }
                }
            }
        }
    }

    /** Strip cancel for the automatic OCR batch. */
    fun cancelOcr() {
        autoOcrCancelled = true
        workManager.cancelUniqueWork(OcrScanWorker.UNIQUE_WORK)
        viewModelScope.launch { repo.settings.setPendingOcrScanTotal(0) }
    }

    /** Strip cancel for the automatic embedding index. */
    fun cancelEmbedding() {
        autoEmbedCancelled = true
        workManager.cancelUniqueWork(EmbeddingIndexWorker.UNIQUE_WORK)
        viewModelScope.launch { repo.settings.setPendingEmbedScanTotal(0) }
    }

    /** Strip/dialog cancel for background and manual object detection. */
    fun cancelObjectIndexing() {
        autoObjectCancelled = true
        manualObjectJob?.cancel()
        manualObjectJob = null
        manualObjectProgress.value = null
        ObjectIndexWorker.cancel(getApplication())
        viewModelScope.launch { repo.settings.setPendingObjectScanTotal(0) }
    }

    /**
     * Detect objects on the explicit photo selection. Requires completed OCR
     * (DONE or WATERMARK_ONLY, including no-text photos): photos still waiting
     * for OCR are skipped and the user is told to run OCR first instead of
     * processing them directly. Selected OCR-ready photos bypass only the
     * heavy-text rule, and progress/ETA stays in the task strip.
     */
    fun detectObjectsSelection() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        if (manualObjectJob?.isActive == true) {
            message.value = R.string.selection_object_busy to emptyList()
            token.value += 1
            return
        }
        val pipeline = Container.objectPipeline
        if (!pipeline.isAvailable()) {
            message.value = R.string.selection_object_no_model to emptyList()
            token.value += 1
            return
        }
        manualObjectJob = viewModelScope.launch {
            val thisJob = coroutineContext[Job]
            try {
                val images = repo.photos(ids).filter { !it.isVideo && it.backupOfPhotoId == null }
                if (images.isEmpty()) {
                    clearSelection()
                    message.value = R.string.selection_object_nothing to emptyList()
                    token.value += 1
                    return@launch
                }
                val ready = images.filter { OcrStatus.from(it.ocrStatus).isComplete }
                if (ready.isEmpty()) {
                    // Keep the selection so the user can tap OCR immediately.
                    message.value = R.string.selection_object_ocr_first to listOf<Any>(images.size)
                    token.value += 1
                    return@launch
                }
                val skippedNoOcr = images.size - ready.size
                clearSelection()
                refreshObjectModel()
                manualObjectProgress.value = TaskProgress(0, ready.size)
                val summary = pipeline.scanSelected(
                    photoIds = ready.map { it.id },
                    onProgress = { done, total ->
                        manualObjectProgress.value = TaskProgress(done, total)
                    },
                    isCancelled = { thisJob?.isActive != true },
                )
                message.value = if (skippedNoOcr > 0) {
                    R.string.selection_object_done_skipped to listOf<Any>(
                        summary.processed,
                        summary.objects,
                        summary.failed,
                        skippedNoOcr,
                    )
                } else {
                    R.string.selection_object_done to listOf<Any>(
                        summary.processed,
                        summary.objects,
                        summary.failed,
                    )
                }
                token.value += 1
            } catch (e: CancellationException) {
                message.value = R.string.selection_object_cancelled to emptyList()
                token.value += 1
                throw e
            } finally {
                if (manualObjectJob === thisJob) {
                    manualObjectProgress.value = null
                    manualObjectJob = null
                }
            }
        }
    }

    /** One "zoom out" step: 3 → 4 → 8, then clamped at 8. */
    fun cycleGridColumns() {
        viewModelScope.launch {
            repo.settings.setGridColumns(GridDensity.next(gridColumns.value))
        }
    }

    /** One pinch-in step: 8 → 4 → 3, then clamped at 3. */
    fun stepGridColumnsBack() {
        viewModelScope.launch {
            repo.settings.setGridColumns(GridDensity.previous(gridColumns.value))
        }
    }

    val state: StateFlow<UiState> = combine(
        combine(selection, selectMode) { sel, mode -> sel to mode },
        syncing,
        combine(message, token) { m, t -> m to t },
    ) { selMode, sync, msg ->
        UiState(
            selection = selMode.first,
            selectMode = selMode.second,
            syncing = sync,
            message = msg.first?.first,
            messageArgs = msg.first?.second ?: emptyList(),
            token = msg.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    /** Enters selection mode from the top-bar Select button (zero selected). */
    fun enterSelection() {
        selection.value = emptySet()
        selectMode.value = true
    }

    /**
     * Tap while selecting: toggles the photo but keeps selection mode active
     * even when the last photo is deselected, so the user can keep picking
     * (or drag a new batch) without re-entering the mode.
     */
    fun toggleSelected(id: Long) {
        selectMode.value = true
        selection.value = selection.value.let { if (id in it) it - id else it + id }
    }

    /** Explicit state, used by swipe-to-select (add or remove while painting). */
    fun setSelected(id: Long, selected: Boolean) {
        selection.value = if (selected) selection.value + id else selection.value - id
        if (selected) selectMode.value = true
    }

    fun selectAll(ids: List<Long>) {
        selection.value = ids.toSet()
        selectMode.value = true
    }

    /**
     * Month/year header tap while selecting: select every photo in the group,
     * or deselect the group when all of them are already selected.
     */
    fun toggleGroupSelection(ids: List<Long>) {
        if (ids.isEmpty()) return
        selection.value = SelectionSwipe.toggledGroup(selection.value, ids)
        selectMode.value = true
    }

    fun clearSelection() {
        selection.value = emptySet()
        selectMode.value = false
    }

    /** Export the selection into a folder chosen with the system tree picker. */
    fun exportSelection(treeUri: android.net.Uri) {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val photos = repo.photos(ids)
            val result = BatchExport.export(getApplication(), photos, treeUri)
            message.value = if (result.failed == 0) {
                R.string.selection_export_done to listOf<Any>(result.ok)
            } else {
                R.string.selection_export_partial to listOf<Any>(result.ok, result.failed)
            }
            token.value += 1
            if (result.ok > 0) clearSelection()
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    /** MediaStore → Room resync, run from pull-to-sync and after mutations. */
    fun sync() {
        if (syncing.value) return
        viewModelScope.launch {
            syncing.value = true
            try {
                val result = repo.syncMediaStore()
                // An explicit sync always reports back — even when the index is
                // already latest (double-tap / pull-to-sync).
                val changed = result.inserted > 0 || result.updated > 0 || result.deleted > 0
                message.value = if (!changed) {
                    R.string.sync_up_to_date to emptyList()
                } else {
                    R.string.sync_done to
                        listOf<Any>(result.inserted, result.updated, result.deleted)
                }
                token.value += 1
                refreshObjectModel()
                maybeStartAutoOcr()
                maybeStartAutoEmbedIndex()
                maybeStartAutoObjectIndex()
            } catch (e: Exception) {
                message.value = R.string.sync_failed to listOf(e.message ?: "?")
                token.value += 1
            } finally {
                syncing.value = false
            }
        }
    }

    // --- multi-select OCR / compress --------------------------------------

    fun ocrSelection(engine: OcrEngineChoice? = null) {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            var ok = 0
            var failed = 0
            val images = repo.photos(ids).filterNot { it.isVideo }
                .sortedWith(com.pocketgallery.data.ocr.OcrOrder.comparator)
            val screens = com.pocketgallery.ocr.OcrScreenKeeper.acquire()
            val pipeline = Container.createOcrPipeline(engine)
            try {
                BatchLoop.forEach(images, thermal = Container.thermal) { photo ->
                    try {
                        val status = pipeline.recognizePhoto(photo.id)
                        if (status == OcrStatus.FAILED) failed++ else ok++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed++
                    }
                }
            } finally {
                pipeline.close()
                screens.close()
            }
            clearSelection()
            message.value = R.string.selection_ocr_done to listOf(ok, failed)
            token.value += 1
        }
    }

    fun compressSelection() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val targetKb = repo.settings.compression.first().targetKb
            val photos = repo.photos(ids)
            val estimate = CompressEstimator.of(photos, targetKb)
            if (estimate.count == 0) {
                message.value = R.string.compress_nothing_eligible to emptyList()
                token.value += 1
                return@launch
            }
            val images = photos.filterNot { it.isVideo }
            pendingCompressIds = images.map { it.id }
            updateWriteGrantState(images)
            pendingCompress.value = estimate
        }
    }

    /**
     * Re-check the grant hints after returning from system settings or after a
     * runtime permission result.
     */
    fun refreshWriteGrantState() {
        if (pendingCompress.value == null) return
        viewModelScope.launch {
            val images = repo.photos(pendingCompressIds).filterNot { it.isVideo }
            updateWriteGrantState(images)
        }
    }

    private suspend fun updateWriteGrantState(images: List<PhotoEntity>) {
        // Probe real write access too: some ROMs claim MANAGE_MEDIA is granted
        // and still show the per-photo "allow modify" dialog on every overwrite.
        // A sample is enough — probing 27k rows one by one would stall the estimate.
        val sample = images.take(WriteRequests.WRITE_PROBE_SAMPLE)
        val writable = sample.isNotEmpty() && sample.all { Container.compressor.canWrite(it) }
        needsWriteGrantState.value = ManageMediaPolicy.shouldOfferOneTimeGrant(
            manageMediaGranted = MediaManageAccess.isGranted(getApplication()),
            locationGranted = MediaManageAccess.hasLocationAccess(getApplication()),
            canWrite = writable,
        )
    }

    /**
     * User accepted the estimate → route write access: write directly when a
     * real `rw` probe passes; otherwise offer one All-files-access settings trip,
     * then only an explicit per-batch consent choice if still not writable.
     */
    fun confirmCompressSelection() {
        pendingCompress.value = null
        needsWriteGrantState.value = false
        if (pendingCompressIds.isEmpty()) return
        routeCompressWriteAccess()
    }

    /** Probes a small sample, then starts the batch the cheapest way possible. */
    private fun routeCompressWriteAccess() {
        val ids = pendingCompressIds
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val sample = repo.photos(ids).asSequence()
                .filterNot { it.isVideo }
                .take(WriteRequests.WRITE_PROBE_SAMPLE)
                .toList()
            val writable = sample.isNotEmpty() && sample.all { Container.compressor.canWrite(it) }
            when (ManageMediaPolicy.planWriteAccess(writable, allFilesPrompted)) {
                WriteAccessPlan.DIRECT -> {
                    pendingCompressIds = emptyList()
                    startCompression(ids)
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

    /** Result of the one-time All-files-access dialog. */
    fun onAllFilesDialogResult(grant: Boolean) {
        allFilesConfirmState.value = false
        allFilesFallbackBatchesState.value = 0
        if (!grant) {
            pendingCompressIds = emptyList()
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
        if (pendingCompressIds.isEmpty()) return
        pendingWriteChunks.clear()
        pendingWriteChunks.addAll(WriteRequests.chunks(pendingCompressIds))
        launchNextWriteChunk()
    }

    fun consumeAllFilesSettingsRequest() {
        allFilesSettingsState.value = false
    }

    /** Back from All-files settings: re-probe; writable → direct write, else offer choice. */
    fun onWriteAccessResume() {
        if (!awaitingAllFilesReturn) return
        awaitingAllFilesReturn = false
        routeCompressWriteAccess()
    }

    /** Creates only the next chunk's PendingIntent — never pre-builds siblings. */
    private fun launchNextWriteChunk() {
        val chunk = pendingWriteChunks.removeFirstOrNull() ?: return
        viewModelScope.launch {
            try {
                pendingWrite.value = repo.prepareWrite(chunk)
            } catch (e: CancellationException) {
                pendingCompressIds = emptyList()
                pendingWriteChunks.clear()
                throw e
            } catch (e: Exception) {
                pendingCompressIds = emptyList()
                pendingWriteChunks.clear()
                message.value = R.string.selection_write_failed to listOf(e.message ?: "?")
                token.value += 1
            }
        }
    }

    fun cancelCompressSelection() {
        pendingCompress.value = null
        needsWriteGrantState.value = false
        allFilesConfirmState.value = false
        allFilesFallbackBatchesState.value = 0
        pendingCompressIds = emptyList()
        pendingWriteChunks.clear()
    }

    /** Result of the system write-consent dialog (compress selection). */
    fun onWriteRequestResult(granted: Boolean) {
        pendingWrite.value = null
        if (!granted) {
            val hadPending = pendingCompressIds.isNotEmpty()
            pendingCompressIds = emptyList()
            pendingWriteChunks.clear()
            if (hadPending) {
                message.value = R.string.selection_write_denied to emptyList()
                token.value += 1
            }
            return
        }
        if (pendingWriteChunks.isNotEmpty()) {
            launchNextWriteChunk()
            return
        }
        val ids = pendingCompressIds
        pendingCompressIds = emptyList()
        if (ids.isEmpty()) return
        startCompression(ids)
    }

    /**
     * Run the batch in the background. The selection is released first so the
     * user can keep browsing while photos are compressed; progress is exposed
     * for the status strip.
     */
    private fun startCompression(ids: List<Long>) {
        clearSelection()
        compressJob = viewModelScope.launch {
            val ok = AtomicInteger(0)
            val failed = AtomicInteger(0)
            val targetKb = repo.settings.compression.first().targetKb
            val images = repo.photos(ids).filterNot { it.isVideo }
            compressProgressState.value = CompressProgress(0, images.size)
            val manager = getApplication<Application>()
                .getSystemService(ActivityManager::class.java)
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
                        compressProgressState.value = CompressProgress(done, total)
                    },
                ) { _, photo ->
                    try {
                        Container.compressor.compress(photo, targetKb)
                        ok.incrementAndGet()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed.incrementAndGet()
                    }
                }
                message.value = R.string.selection_compress_done to
                    listOf<Any>(Format.count(ok.get()), Format.count(failed.get()))
                token.value += 1
            } catch (e: CancellationException) {
                message.value = R.string.selection_compress_cancelled to emptyList()
                token.value += 1
                throw e
            } finally {
                // A cancelled batch may finish after the user started another
                // one; only clear the handle if it is still this job.
                if (compressJob === coroutineContext[Job]) {
                    compressProgressState.value = null
                    compressJob = null
                }
            }
        }
    }

    /** Strip cancel for the manual compression batch. */
    fun cancelCompression() {
        compressJob?.cancel()
        compressJob = null
        compressProgressState.value = null
    }
}
