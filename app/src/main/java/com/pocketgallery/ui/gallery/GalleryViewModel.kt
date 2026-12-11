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
import com.pocketgallery.data.GalleryRepository.ArchiveResult
import com.pocketgallery.data.compress.CompressionMath
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.ocr.BatchLoop
import com.pocketgallery.data.ocr.ParallelBatch
import com.pocketgallery.data.rules.PlannedChange
import com.pocketgallery.data.rules.WriteScope
import com.pocketgallery.data.settings.GridDensity
import com.pocketgallery.embedding.EmbeddingIndexWorker
import com.pocketgallery.ocr.OcrScanWorker
import com.pocketgallery.ui.common.ArchiveFeedback
import com.pocketgallery.ui.common.ManageMediaPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Gallery grid + selection + filter. OCR / compress / apply-rules actions
 * join the selection bar in phases 3–4; archive/album live here (no delete).
 */
class GalleryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository

    data class UiState(
        val selection: Set<Long> = emptySet(),
        /** Temporary grid filter: show only the selected photos. */
        val selectionOnly: Boolean = false,
        val syncing: Boolean = false,
        val showArchived: Boolean = false,
        /** Snackbar text (already resolved to a resource string id). */
        val message: Int? = null,
        val messageArgs: List<Any> = emptyList(),
        val token: Int = 0, // bump so identical messages retrigger the snackbar
    )

    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val selectionOnly = MutableStateFlow(false)
    private val syncing = MutableStateFlow(false)
    private val showArchived = MutableStateFlow(false)
    private val message = MutableStateFlow<Pair<Int, List<Any>>?>(null)
    private val token = MutableStateFlow(0)

    /** Dry-run plans for "apply rules to selection"; non-null → show preview. */
    private val pendingRulePlans = MutableStateFlow<List<PlannedChange>?>(null)
    val pendingPlans: StateFlow<List<PlannedChange>?> = pendingRulePlans

    /** Non-null → the UI launches the MediaStore write-consent dialog. */
    private val pendingWrite = MutableStateFlow<PendingIntent?>(null)
    val writeRequest: StateFlow<PendingIntent?> = pendingWrite
    private var pendingCompressIds: List<Long> = emptyList()
    private var pendingRuleWritePlans: List<PlannedChange>? = null

    /** Archive request waiting for the system write-consent result. */
    private data class PendingArchive(val ids: List<Long>, val archived: Boolean)
    private var pendingArchive: PendingArchive? = null

    /** Non-null → show the compress estimate confirmation. */
    private val pendingCompress = MutableStateFlow<CompressEstimate?>(null)
    val compressEstimate: StateFlow<CompressEstimate?> = pendingCompress

    /** Set while a batch compression runs, so the top bar can show progress. */
    data class CompressProgress(val done: Int, val total: Int)
    private val compressProgressState = MutableStateFlow<CompressProgress?>(null)
    val compressProgress: StateFlow<CompressProgress?> = compressProgressState
    private var compressJob: Job? = null

    /**
     * "Remove the original directly" checkbox in the estimate dialog. Off by
     * default: the original is kept in the visible originals album. Ticking it
     * discards only the pre-compression copy, never the compressed photo.
     */
    private val discardOriginal = MutableStateFlow(false)
    val discardOriginalOnCompress: StateFlow<Boolean> = discardOriginal

    /**
     * Whether the compress estimate dialog should offer the one-time
     * "modify media" grant. Android needs MANAGE_MEDIA plus ACCESS_MEDIA_LOCATION
     * for silent writes; a real `rw` probe also catches OEM builds that still
     * demand per-photo consent.
     */
    private val needsWriteGrantState = MutableStateFlow(false)
    val needsWriteGrant: StateFlow<Boolean> = needsWriteGrantState

    fun setDiscardOriginal(discard: Boolean) {
        discardOriginal.value = discard
    }

    /** Custom albums for the add-to-album chooser (system = buckets, implicit). */
    val customAlbums: StateFlow<List<com.pocketgallery.data.db.entity.AlbumEntity>> =
        repo.observeAlbums()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val photos: StateFlow<List<PhotoEntity>> =
        repo.observeGallery()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val archived: StateFlow<List<PhotoEntity>> =
        repo.observeArchived()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Persisted grid density (3/4/8/16 columns). */
    val gridColumns: StateFlow<Int> = repo.settings.gridColumns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridDensity.LEVELS.first())

    private val workManager = WorkManager.getInstance(app)

    data class OcrProgress(val done: Int, val total: Int)
    data class EmbedProgress(val pending: Int)

    /** Non-null while the automatic OCR batch is running. */
    val ocrProgress: StateFlow<OcrProgress?> = combine(
        repo.observePendingOcrCount(),
        repo.settings.pendingOcrScanTotal,
        workManager.getWorkInfosForUniqueWorkFlow(OcrScanWorker.UNIQUE_WORK),
    ) { pending, scanTotal, infos ->
        val active = infos.any {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
        }
        if (active && scanTotal > 0) {
            val total = scanTotal.toInt()
            OcrProgress((total - pending).coerceIn(0, total), total)
        } else {
            null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Non-null while semantic embedding indexing is running. */
    val embedProgress: StateFlow<EmbedProgress?> = combine(
        repo.observePendingEmbeddingCount(),
        workManager.getWorkInfosForUniqueWorkFlow(EmbeddingIndexWorker.UNIQUE_WORK),
    ) { pending, infos ->
        val active = infos.any {
            it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
        }
        if (active) EmbedProgress(pending = pending) else null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Auto OCR starts after indexing; cancelling it does not restart this session. */
    private var autoOcrCancelled = false
    private var autoEmbedCancelled = false

    init {
        maybeStartAutoOcr()
        maybeStartAutoEmbedIndex()
    }

    private fun maybeStartAutoOcr() {
        if (autoOcrCancelled) return
        viewModelScope.launch {
            val automation = repo.settings.automation.first()
            if (automation.autoOcr && repo.pendingOcrCount() > 0) {
                OcrScanWorker.enqueue(getApplication())
            }
        }
    }

    private fun maybeStartAutoEmbedIndex() {
        if (autoEmbedCancelled) return
        viewModelScope.launch {
            runCatching {
                val automation = repo.settings.automation.first()
                Container.embeddingPipeline.ensureIndexFingerprint()
                if (automation.autoEmbedIndex && Container.embeddingPipeline.isAvailable() && Container.embeddingPipeline.pendingCount() > 0) {
                    EmbeddingIndexWorker.enqueue(getApplication())
                }
            }
        }
    }

    /** Top-bar cancel for the automatic OCR batch. */
    fun cancelOcr() {
        autoOcrCancelled = true
        workManager.cancelUniqueWork(OcrScanWorker.UNIQUE_WORK)
        viewModelScope.launch { repo.settings.setPendingOcrScanTotal(0) }
    }

    /** Top-bar cancel for the automatic embedding index. */
    fun cancelEmbedding() {
        autoEmbedCancelled = true
        workManager.cancelUniqueWork(EmbeddingIndexWorker.UNIQUE_WORK)
    }

    /** One "zoom out" step: 3 → 4 → 8 → 16 → 3. */
    fun cycleGridColumns() {
        viewModelScope.launch {
            repo.settings.setGridColumns(GridDensity.next(gridColumns.value))
        }
    }

    /** One pinch-in step: 16 → 8 → 4 → 3 → 16. */
    fun stepGridColumnsBack() {
        viewModelScope.launch {
            repo.settings.setGridColumns(GridDensity.previous(gridColumns.value))
        }
    }

    val state: StateFlow<UiState> = combine(
        combine(selection, selectionOnly) { sel, only -> sel to only },
        syncing, showArchived,
        combine(message, token) { m, t -> m to t },
    ) { selOnly, sync, archived, msg ->
        UiState(
            selection = selOnly.first,
            selectionOnly = selOnly.second,
            syncing = sync,
            showArchived = archived,
            message = msg.first?.first,
            messageArgs = msg.first?.second ?: emptyList(),
            token = msg.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun toggleSelected(id: Long) {
        val next = selection.value.let { if (id in it) it - id else it + id }
        selection.value = next
        if (next.isEmpty()) selectionOnly.value = false
    }

    /** Explicit state, used by swipe-to-select (add or remove while painting). */
    fun setSelected(id: Long, selected: Boolean) {
        val next = if (selected) selection.value + id else selection.value - id
        selection.value = next
        if (next.isEmpty()) selectionOnly.value = false
    }

    fun selectAll(ids: List<Long>) {
        selection.value = ids.toSet()
    }

    fun clearSelection() {
        selection.value = emptySet()
        selectionOnly.value = false
    }

    /** "Show selected only" toggle in the selection bar. */
    fun setSelectionOnly(enabled: Boolean) {
        selectionOnly.value = enabled && selection.value.isNotEmpty()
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
            if (result.ok > 0) {
                selection.value = emptySet()
                selectionOnly.value = false
            }
        }
    }

    fun setShowArchived(archived: Boolean) {
        showArchived.value = archived
        selection.value = emptySet()
        selectionOnly.value = false
    }

    fun consumeMessage() {
        message.value = null
    }

    /** MediaStore → Room resync, run from the top bar and after mutations. */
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
                maybeStartAutoOcr()
                maybeStartAutoEmbedIndex()
            } catch (e: Exception) {
                message.value = R.string.sync_failed to listOf(e.message ?: "?")
                token.value += 1
            } finally {
                syncing.value = false
            }
        }
    }

    fun requestArchiveSelected() = archiveSelection(true)

    fun requestUnarchiveSelected() = archiveSelection(false)

    /**
     * Moving a MediaStore row needs write consent (or MANAGE_MEDIA). Ask once
     * for the whole selection; if the request cannot be created we still try
     * the move directly — OEM builds differ on whether consent is required.
     */
    private fun archiveSelection(archive: Boolean) {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        pendingWrite.value = null
        pendingArchive = PendingArchive(ids, archive)
        viewModelScope.launch {
            try {
                pendingWrite.value = repo.prepareWrite(ids)
            } catch (e: CancellationException) {
                pendingArchive = null
                throw e
            } catch (e: Exception) {
                // Consent already held, or unsupported: try the move anyway.
                pendingArchive = null
                applyArchive(ids, archive)
            }
        }
    }

    private fun applyArchive(ids: List<Long>, archived: Boolean) {
        viewModelScope.launch {
            val result = try {
                repo.setArchived(ids, archived)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ArchiveResult()
            }
            selection.value = emptySet()
            selectionOnly.value = false
            val (res, args) = if (result.updated == 0) {
                ArchiveFeedback.failure(getApplication(), archived)
            } else {
                ArchiveFeedback.message(getApplication(), archived, result)
            }
            message.value = res to args
            token.value += 1
        }
    }

    /**
     * Add the selection to the chosen custom albums, optionally creating one
     * first. System albums are buckets — membership there is implicit, so the
     * chooser only offers custom albums.
     */
    fun addSelectionToAlbums(albumIds: List<Long>, newAlbumName: String?) {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val target = albumIds.toMutableList()
            newAlbumName?.trim()?.takeIf { it.isNotBlank() }?.let { name ->
                // Typing the name of an existing album must select it instead
                // of trying to create a duplicate (which used to add nothing).
                val albumId = com.pocketgallery.ui.albums.matchingAlbumId(
                    customAlbums.value,
                    name,
                ) ?: repo.createCustomAlbum(name)
                albumId?.let(target::add)
            }
            target.distinct().forEach { repo.addToAlbum(it, ids) }
            selection.value = emptySet()
            selectionOnly.value = false
        }
    }

    // --- multi-select OCR / compress / rules (phase 4 follow-up) ----------

    fun ocrSelection() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            var ok = 0
            var failed = 0
            val images = repo.photos(ids).filterNot { it.isVideo }
            BatchLoop.forEach(images) { photo ->
                try {
                    val status = Container.ocrPipeline.recognizePhoto(photo.id)
                    if (status == OcrStatus.FAILED) failed++ else ok++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failed++
                }
            }
            selection.value = emptySet()
            selectionOnly.value = false
            message.value = R.string.selection_ocr_done to listOf(ok, failed)
            token.value += 1
        }
    }

    fun compressSelection() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        // Each batch starts with originals kept; discarding is opt-in.
        discardOriginal.value = false
        viewModelScope.launch {
            val targetKb = repo.settings.compression.first().targetKb
            val photos = repo.photos(ids)
            val estimate = CompressEstimator.of(photos, targetKb)
            if (estimate.count == 0) return@launch
            val images = photos.filterNot { it.isVideo }
            pendingCompressIds = images.map { it.id }
            updateWriteGrantState(images)
            pendingCompress.value = estimate
        }
    }

    /**
     * Re-check the grant hints after returning from system settings or after a
     * runtime permission result. The settings page has no result callback.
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
        val writable = images.isNotEmpty() && images.all { Container.compressor.canWrite(it) }
        needsWriteGrantState.value = ManageMediaPolicy.shouldOfferOneTimeGrant(
            manageMediaGranted = MediaManageAccess.isGranted(getApplication()),
            locationGranted = MediaManageAccess.hasLocationAccess(getApplication()),
            canWrite = writable,
        )
    }

    /** Top-bar compress button: guides the user when nothing is selected. */
    fun compressSelectedOrHint() {
        if (selection.value.isEmpty()) {
            message.value = R.string.compress_select_first to emptyList()
            token.value += 1
        } else {
            compressSelection()
        }
    }

    /** User accepted the estimate → ask the OS for write access. */
    fun confirmCompressSelection() {
        pendingCompress.value = null
        needsWriteGrantState.value = false
        val ids = pendingCompressIds
        if (ids.isEmpty()) return
        viewModelScope.launch {
            // Always request consent for the whole selection. A successful `rw`
            // probe does not prove that the actual `wt` overwrite will be
            // silent (MIUI prompts per photo), while createWriteRequest covers
            // every URI in one dialog — and is silent once MANAGE_MEDIA plus
            // ACCESS_MEDIA_LOCATION are granted.
            try {
                pendingWrite.value = repo.prepareWrite(ids)
            } catch (e: Exception) {
                pendingCompressIds = emptyList()
                message.value = R.string.selection_write_failed to listOf(e.message ?: "?")
                token.value += 1
            }
        }
    }

    fun cancelCompressSelection() {
        pendingCompress.value = null
        needsWriteGrantState.value = false
        pendingCompressIds = emptyList()
    }

    /** Result of the system write-consent dialog (compress selection / rules). */
    fun onWriteRequestResult(granted: Boolean) {
        pendingWrite.value = null
        val archive = pendingArchive
        pendingArchive = null
        if (archive != null) {
            if (granted) {
                applyArchive(archive.ids, archive.archived)
            } else {
                message.value = R.string.archive_write_denied to emptyList()
                token.value += 1
            }
            return
        }
        val rulePlans = pendingRuleWritePlans
        pendingRuleWritePlans = null
        if (rulePlans != null) {
            if (granted) {
                executeSelectionRules(rulePlans)
            } else {
                message.value = R.string.selection_write_denied to emptyList()
                token.value += 1
            }
            return
        }
        val ids = pendingCompressIds
        pendingCompressIds = emptyList()
        if (ids.isEmpty()) return
        if (!granted) {
            message.value = R.string.selection_write_denied to emptyList()
            token.value += 1
            return
        }
        startCompression(ids)
    }

    /**
     * Run the batch in the background. The selection is released first so the
     * user can keep browsing while photos are compressed; progress is exposed
     * for the top-bar indicator.
     */
    private fun startCompression(ids: List<Long>) {
        selection.value = emptySet()
        selectionOnly.value = false
        val retain = !discardOriginal.value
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
                // Each photo is independent, so overlap a few encodes. The
                // work is CPU-bound (decode + WebP), hence a small cap; the
                // dispatcher keeps it off the main thread. Every heavy stage in
                // Compressor checks the job, so cancel takes effect within a
                // photo instead of after the whole batch.
                ParallelBatch.forEach(
                    items = images,
                    workers = workers,
                    dispatcher = Dispatchers.Default,
                    onProgress = { done, total ->
                        compressProgressState.value = CompressProgress(done, total)
                    },
                ) { _, photo ->
                    try {
                        Container.compressor.compress(photo, targetKb, retainOriginal = retain)
                        ok.incrementAndGet()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed.incrementAndGet()
                    }
                }
                message.value = R.string.selection_compress_done to
                    listOf<Any>(ok.get(), failed.get())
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

    /** Top-bar cancel for the manual compression batch. */
    fun cancelCompression() {
        compressJob?.cancel()
        compressJob = null
        compressProgressState.value = null
    }

    /** Dry-run the enabled rules for the selection; result shows a preview. */
    fun prepareSelectionRules() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            try {
                val plans = Container.ruleRunner.dryRun(
                    photos = repo.photos(ids),
                    rules = repo.rules().filter { it.enabled },
                    membership = repo.albumMembershipMap(),
                )
                if (plans.isEmpty()) {
                    message.value = R.string.rule_dry_run_empty to emptyList()
                    token.value += 1
                } else {
                    pendingRulePlans.value = plans
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = R.string.rules_run_failed to emptyList()
                token.value += 1
            }
        }
    }

    fun confirmSelectionRules() {
        val plans = pendingRulePlans.value ?: return
        pendingRulePlans.value = null
        val writeIds = WriteScope.writePhotoIds(plans)
        if (writeIds.isEmpty()) {
            executeSelectionRules(plans)
            return
        }
        viewModelScope.launch {
            try {
                pendingRuleWritePlans = plans
                pendingWrite.value = repo.prepareWrite(writeIds)
            } catch (e: Exception) {
                // Consent could not be requested (e.g. already granted).
                executeSelectionRules(plans)
            }
        }
    }

    private fun executeSelectionRules(plans: List<PlannedChange>) {
        viewModelScope.launch {
            try {
                val result = Container.ruleRunner.execute(
                    plans = plans,
                    globalTargetKb = repo.settings.compression.first().targetKb,
                )
                selection.value = emptySet()
                selectionOnly.value = false
                message.value = R.string.rules_run_done to listOf(result.processed, result.failed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message.value = R.string.rules_run_failed to emptyList()
            }
            token.value += 1
        }
    }

    fun cancelSelectionRules() {
        pendingRulePlans.value = null
    }
}
