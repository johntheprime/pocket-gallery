package com.pocketgallery.ui.gallery

import android.app.Application
import android.app.PendingIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.R
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.model.OcrStatus
import com.pocketgallery.data.ocr.BatchLoop
import com.pocketgallery.data.rules.PlannedChange
import com.pocketgallery.data.rules.WriteScope
import com.pocketgallery.data.settings.GridDensity
import com.pocketgallery.ui.common.TrashPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gallery grid + selection + filter. OCR / compress / apply-rules actions
 * join the selection bar in phases 3–4; delete/archive/album live here.
 */
class GalleryViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository

    data class UiState(
        val selection: Set<Long> = emptySet(),
        val syncing: Boolean = false,
        val showArchived: Boolean = false,
        /** Non-null → launch this system trash confirm; cleared after launch. */
        val pendingTrash: PendingIntent? = null,
        /** Snackbar text (already resolved to a resource string id). */
        val message: Int? = null,
        val messageArgs: List<Any> = emptyList(),
        val token: Int = 0, // bump so identical messages retrigger the snackbar
    )

    private val selection = MutableStateFlow<Set<Long>>(emptySet())
    private val syncing = MutableStateFlow(false)
    private val showArchived = MutableStateFlow(false)
    private val pendingTrash = MutableStateFlow<PendingIntent?>(null)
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

    /** Non-null → show the compress estimate confirmation. */
    private val pendingCompress = MutableStateFlow<CompressEstimate?>(null)
    val compressEstimate: StateFlow<CompressEstimate?> = pendingCompress

    /** Set while a batch compression runs, so the top bar can show progress. */
    data class CompressProgress(val done: Int, val total: Int)
    private val compressProgressState = MutableStateFlow<CompressProgress?>(null)
    val compressProgress: StateFlow<CompressProgress?> = compressProgressState

    /** "Keep original" checkbox in the estimate dialog; off by default. */
    private val keepOriginal = MutableStateFlow(false)
    val keepOriginalOnCompress: StateFlow<Boolean> = keepOriginal

    fun setKeepOriginal(keep: Boolean) {
        keepOriginal.value = keep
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
        selection, syncing, showArchived, pendingTrash,
        combine(message, token) { m, t -> m to t },
    ) { sel, sync, archived, trash, msg ->
        UiState(
            selection = sel,
            syncing = sync,
            showArchived = archived,
            pendingTrash = trash,
            message = msg.first?.first,
            messageArgs = msg.first?.second ?: emptyList(),
            token = msg.second,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun toggleSelected(id: Long) {
        selection.value = selection.value.let { if (id in it) it - id else it + id }
    }

    /** Explicit state, used by swipe-to-select (add or remove while painting). */
    fun setSelected(id: Long, selected: Boolean) {
        selection.value = if (selected) selection.value + id else selection.value - id
    }

    fun selectAll(ids: List<Long>) {
        selection.value = ids.toSet()
    }

    fun clearSelection() {
        selection.value = emptySet()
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
            if (result.ok > 0) selection.value = emptySet()
        }
    }

    fun setShowArchived(archived: Boolean) {
        showArchived.value = archived
        selection.value = emptySet()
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
            } catch (e: Exception) {
                message.value = R.string.sync_failed to listOf(e.message ?: "?")
                token.value += 1
            } finally {
                syncing.value = false
            }
        }
    }

    /** Queues a system trash request for the selection; UI launches it. */
    fun requestDelete() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            try {
                pendingTrash.value = repo.prepareTrash(ids)
            } catch (e: Exception) {
                message.value = R.string.sync_failed to listOf(e.message ?: "?")
                token.value += 1
            }
        }
    }

    /** Called right after the trash IntentSender result — resync the grid. */
    fun onTrashLaunched() = onTrashResult(true)

    fun onTrashResult(osResultOk: Boolean) {
        pendingTrash.value = null
        if (!TrashPolicy.shouldRemoveLocalRow(osResultOk)) return
        selection.value = emptySet()
        message.value = R.string.trash_done to emptyList()
        token.value += 1
        sync()
    }

    fun requestArchiveSelected() = archiveSelection(true)

    fun requestUnarchiveSelected() = archiveSelection(false)

    private fun archiveSelection(archive: Boolean) {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            repo.setArchived(ids, archive)
            selection.value = emptySet()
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
                repo.createCustomAlbum(name)?.let { target.add(it) }
            }
            target.forEach { repo.addToAlbum(it, ids) }
            selection.value = emptySet()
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
            message.value = R.string.selection_ocr_done to listOf(ok, failed)
            token.value += 1
        }
    }

    fun compressSelection() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        // Each batch starts with the option unselected, as requested.
        keepOriginal.value = false
        viewModelScope.launch {
            val targetKb = repo.settings.compression.first().targetKb
            val photos = repo.photos(ids)
            val estimate = CompressEstimator.of(photos, targetKb)
            if (estimate.count == 0) return@launch
            pendingCompressIds = photos.filterNot { it.isVideo }.map { it.id }
            pendingCompress.value = estimate
        }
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
        val ids = pendingCompressIds
        if (ids.isEmpty()) return
        viewModelScope.launch {
            // MANAGE_MEDIA is not enough on every OEM build: MIUI reports the
            // special access as granted while MediaProvider still rejects the
            // in-place overwrite ("no access to content://media/..."). Probe a
            // real read-write descriptor and fall back to the system write
            // consent dialog when the fast path is unavailable.
            val images = repo.photos(ids).filterNot { it.isVideo }
            val writable = images.isNotEmpty() && images.all { Container.compressor.canWrite(it) }
            if (writable) {
                onWriteRequestResult(granted = true)
                return@launch
            }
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
        pendingCompressIds = emptyList()
    }

    /** Result of the system write-consent dialog (compress selection / rules). */
    fun onWriteRequestResult(granted: Boolean) {
        pendingWrite.value = null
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
        val keep = keepOriginal.value
        viewModelScope.launch {
            var ok = 0
            var failed = 0
            val targetKb = repo.settings.compression.first().targetKb
            val images = repo.photos(ids).filterNot { it.isVideo }
            compressProgressState.value = CompressProgress(0, images.size)
            try {
                // Decode/WebP work is heavy: keep it off the main thread or the
                // whole UI freezes and the OS suggests killing the app.
                withContext(Dispatchers.Default) {
                    BatchLoop.forEach(
                        images,
                        pauseBetweenMs = 150,
                        onProgress = { done, total ->
                            compressProgressState.value = CompressProgress(done, total)
                        },
                    ) { photo ->
                        try {
                            Container.compressor.compress(photo, targetKb, keepOriginal = keep)
                            ok++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failed++
                        }
                    }
                }
                message.value = R.string.selection_compress_done to listOf(ok, failed)
                token.value += 1
            } finally {
                compressProgressState.value = null
            }
        }
    }

    /** Dry-run the enabled rules for the selection; result shows a preview. */
    fun prepareSelectionRules() {
        val ids = selection.value.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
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
        }
    }

    fun confirmSelectionRules() {
        val plans = pendingRulePlans.value ?: return
        pendingRulePlans.value = null
        val compressIds = WriteScope.compressPhotoIds(plans)
        if (compressIds.isEmpty()) {
            executeSelectionRules(plans)
            return
        }
        viewModelScope.launch {
            try {
                pendingRuleWritePlans = plans
                pendingWrite.value = repo.prepareWrite(compressIds)
            } catch (e: Exception) {
                // Consent could not be requested (e.g. already granted).
                executeSelectionRules(plans)
            }
        }
    }

    private fun executeSelectionRules(plans: List<PlannedChange>) {
        viewModelScope.launch {
            val result = Container.ruleRunner.execute(
                plans = plans,
                globalTargetKb = repo.settings.compression.first().targetKb,
            )
            if (result.deletePhotoIds.isNotEmpty()) {
                pendingTrash.value = repo.prepareTrash(result.deletePhotoIds)
            }
            selection.value = emptySet()
            message.value = R.string.rules_run_done to listOf(result.processed, result.failed)
            token.value += 1
        }
    }

    fun cancelSelectionRules() {
        pendingRulePlans.value = null
    }
}
