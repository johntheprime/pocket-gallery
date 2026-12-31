package com.pocketgallery.ui.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pocketgallery.BuildConfig
import com.pocketgallery.Container
import com.pocketgallery.LocaleManager
import com.pocketgallery.R
import com.pocketgallery.data.compress.OriginalsSummary
import com.pocketgallery.data.detection.ObjectEligibilitySummary
import com.pocketgallery.data.detection.ObjectHeavyText
import com.pocketgallery.data.detection.YoloModelInfo
import com.pocketgallery.data.detection.YoloModelStore
import com.pocketgallery.data.embedding.ClipModelInfo
import com.pocketgallery.data.embedding.ClipModelStore
import com.pocketgallery.data.media.Blocklist
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.ocr.OcrEngineChoice
import com.pocketgallery.data.ocr.OcrEngines
import com.pocketgallery.data.ocr.PaddleModelInfo
import com.pocketgallery.data.ocr.PaddleModelStore
import com.pocketgallery.data.settings.AppLanguage
import com.pocketgallery.data.settings.AppOrientation
import com.pocketgallery.data.settings.AutomationSettings
import com.pocketgallery.data.settings.CompressionSettings
import com.pocketgallery.data.settings.DockItemStyle
import com.pocketgallery.data.settings.DockSettings
import com.pocketgallery.data.settings.LanguageStore
import com.pocketgallery.data.settings.ResultLimit
import com.pocketgallery.data.settings.SearchFileNameDisplay
import com.pocketgallery.detection.ObjectIndexWorker
import com.pocketgallery.embedding.EmbeddingIndexWorker
import com.pocketgallery.ocr.OcrScanWorker
import com.pocketgallery.ui.common.Format
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository
    private val appContext = app.applicationContext

    data class UiState(
        val blocklist: List<String> = emptyList(),
        val blocklistInput: String = "",
        val blocklistError: Boolean = false,
        val compression: CompressionSettings = CompressionSettings(),
        val automation: AutomationSettings = AutomationSettings(),
        val longPressSelect: Boolean = true,
        val selectionDragHintEnabled: Boolean = true,
        val resultLimit: Int = ResultLimit.DEFAULT,
        val fileNameDisplay: SearchFileNameDisplay = SearchFileNameDisplay(),
        val totalPhotoCount: Int = 0,
        val dock: DockSettings = DockSettings(),
        val ocrEngine: OcrEngineChoice = OcrEngineChoice.DEFAULT,
        val manageMediaGranted: Boolean = false,
        val languageTag: String = "",
        val orientation: AppOrientation = AppOrientation.DEFAULT,
        val styleKey: String = "meadow",
        val appVersion: String = BuildConfig.VERSION_NAME,
        val versionCode: Int = BuildConfig.VERSION_CODE,
        val author: String = AUTHOR,
        val projectUrl: String = PROJECT_URL,
        val buildDate: String = BuildConfig.BUILD_DATE,
        val buildType: String = if (BuildConfig.DEBUG) "Debug" else "Release",
    )

    companion object {
        const val AUTHOR = "John"
        const val PROJECT_URL = "https://github.com/johntheprime/pocket-gallery"
    }

    private val input = MutableStateFlow("")
    private val error = MutableStateFlow(false)
    private val manageMediaGranted = MutableStateFlow(MediaManageAccess.isGranted(appContext))
    private val languageStore = LanguageStore(appContext)
    private val language = MutableStateFlow(languageStore.tag)
    private val orientation = Container.orientation

    private val toggles = combine(
        combine(manageMediaGranted, language, orientation.flow) { granted, tag, orientation ->
            GrantedTagOrientation(granted, tag, orientation)
        },
        combine(repo.settings.automation, repo.settings.themeStyle) { automation, style ->
            automation to style
        },
        combine(
            repo.settings.longPressSelect,
            repo.settings.selectionDragHintEnabled,
            repo.settings.resultLimit,
            repo.observeTotalPhotoCount(),
        ) { longPress, dragHint, resultLimit, count ->
            SelectionToggles(longPress, dragHint, resultLimit, count)
        },
        repo.settings.dock,
        combine(repo.settings.ocrEngine, repo.settings.searchFileNameDisplay) { ocrEngine, fileName ->
            ocrEngine to fileName
        },
    ) { grantedAndTag, automationAndStyle, selectionToggles, dock, engineAndFileName ->
        Toggles(
            manageMediaGranted = grantedAndTag.granted,
            languageTag = grantedAndTag.tag,
            orientation = grantedAndTag.orientation,
            automation = automationAndStyle.first,
            styleKey = automationAndStyle.second,
            longPressSelect = selectionToggles.longPressSelect,
            selectionDragHintEnabled = selectionToggles.dragHintEnabled,
            resultLimit = selectionToggles.resultLimit,
            fileNameDisplay = engineAndFileName.second,
            totalPhotoCount = selectionToggles.totalPhotoCount,
            dock = dock,
            ocrEngine = engineAndFileName.first,
        )
    }

    val state: StateFlow<UiState> = combine(
        repo.observeBlocklist(), input, error, repo.settings.compression, toggles,
    ) { blocklist, text, err, compression, toggles ->
        UiState(
            blocklist = blocklist.sorted(),
            blocklistInput = text,
            blocklistError = err,
            compression = compression,
            automation = toggles.automation,
            longPressSelect = toggles.longPressSelect,
            selectionDragHintEnabled = toggles.selectionDragHintEnabled,
            resultLimit = toggles.resultLimit,
            fileNameDisplay = toggles.fileNameDisplay,
            totalPhotoCount = toggles.totalPhotoCount,
            dock = toggles.dock,
            ocrEngine = toggles.ocrEngine,
            manageMediaGranted = toggles.manageMediaGranted,
            languageTag = toggles.languageTag,
            orientation = toggles.orientation,
            styleKey = toggles.styleKey,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private data class SelectionToggles(
        val longPressSelect: Boolean,
        val dragHintEnabled: Boolean,
        val resultLimit: Int,
        val totalPhotoCount: Int,
    )

    private data class GrantedTagOrientation(
        val granted: Boolean,
        val tag: String,
        val orientation: AppOrientation,
    )

    private data class Toggles(
        val manageMediaGranted: Boolean,
        val languageTag: String,
        val orientation: AppOrientation,
        val automation: AutomationSettings,
        val styleKey: String,
        val longPressSelect: Boolean,
        val selectionDragHintEnabled: Boolean,
        val resultLimit: Int,
        val fileNameDisplay: SearchFileNameDisplay,
        val totalPhotoCount: Int,
        val dock: DockSettings,
        val ocrEngine: OcrEngineChoice,
    )

    data class SyncUi(
        val running: Boolean = false,
        val banner: com.pocketgallery.ui.common.OneShotMessage.Banner<Pair<Int, List<Any>>>? = null,
    )

    private val syncMessage = com.pocketgallery.ui.common.OneShotMessage<Pair<Int, List<Any>>>()
    private val syncUi = MutableStateFlow(SyncUi())
    val sync: StateFlow<SyncUi> = syncUi

    /** Backup originals kept in the system album; drives the safety card. */
    val originals: StateFlow<OriginalsSummary> = repo.observeOriginalsSummary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OriginalsSummary())

    /** True while the Advanced "Rebuild semantic index" work is queued/running. */
    val rebuilding: StateFlow<Boolean> = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWorkFlow(EmbeddingIndexWorker.UNIQUE_WORK)
        .map { infos ->
            infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** True while a bulk OCR scan is queued/running; blocks starting another. */
    val ocrActive: StateFlow<Boolean> = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWorkFlow(OcrScanWorker.UNIQUE_WORK)
        .map { infos ->
            infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** True while background object detection is queued/running. */
    val objectActive: StateFlow<Boolean> = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWorkFlow(ObjectIndexWorker.UNIQUE_WORK)
        .map { infos ->
            infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** OCR completion / low-text eligibility counts for automatic object detection. */
    val objectEligibility: StateFlow<ObjectEligibilitySummary> = repo.observeObjectEligibility()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ObjectEligibilitySummary())

    /** OCR line count at/above which automatic object detection treats a photo as heavy-text. */
    val objectHeavyTextLines: StateFlow<Int> = repo.settings.objectHeavyTextLines
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ObjectHeavyText.DEFAULT_LINES,
        )

    fun setObjectHeavyTextLines(lines: Int) {
        viewModelScope.launch { repo.settings.setObjectHeavyTextLines(lines) }
    }

    fun setInput(text: String) {
        input.value = text
        error.value = false
    }

    fun addBlocklistEntry() {
        val entry = Blocklist.normalize(input.value)
        if (entry.isBlank()) return
        viewModelScope.launch {
            val current = repo.observeBlocklist().first()
            if (entry.lowercase() in current.map { it.lowercase() }) {
                error.value = true
                return@launch
            }
            repo.setBlocklist(current + entry)
            input.value = ""
        }
    }

    fun removeBlocklistEntry(entry: String) {
        viewModelScope.launch {
            val current = repo.observeBlocklist().first()
            repo.setBlocklist(current - entry)
        }
    }

    fun setCompressionTargetKb(kb: Int) {
        viewModelScope.launch { repo.settings.setCompressionTargetKb(kb) }
    }

    /**
     * Turning Automatic OCR on starts pending OCR immediately (optionally with
     * the engine chosen in the >5,000-photo reminder). Turning it off stops an
     * automatically started scan; manual OCR/re-runs keep running.
     */
    fun setAutoOcr(enabled: Boolean, engine: OcrEngineChoice? = null) {
        viewModelScope.launch {
            val resolved = if (enabled) {
                engine?.let { OcrEngines.resolve(appContext, it) }
            } else {
                null
            }
            if (resolved != null) repo.settings.setOcrEngine(resolved)
            repo.settings.setAutoOcr(enabled)
            if (enabled) {
                if (repo.pendingOcrCount() > 0) {
                    OcrScanWorker.enqueue(appContext, engine = resolved, auto = true)
                }
            } else if (OcrScanWorker.cancelAutomaticIfActive(appContext)) {
                repo.settings.setPendingOcrScanTotal(0)
            }
        }
    }

    fun setAutoEmbedIndex(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setAutoEmbedIndex(enabled) }
    }

    fun setOcrBatteryGateEnabled(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setOcrBatteryGateEnabled(enabled) }
    }

    fun setLongPressSelect(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setLongPressSelect(enabled) }
    }

    fun setSelectionDragHintEnabled(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setSelectionDragHintEnabled(enabled) }
    }

    fun setResultLimit(limit: Int) {
        viewModelScope.launch { repo.settings.setResultLimit(limit) }
    }

    fun setSearchFileNameEnabled(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setSearchFileNameEnabled(enabled) }
    }

    fun setSearchFileNameSizeSp(sizeSp: Int) {
        viewModelScope.launch { repo.settings.setSearchFileNameSizeSp(sizeSp) }
    }

    fun setSearchFileNameColorArgb(argb: Long) {
        viewModelScope.launch { repo.settings.setSearchFileNameColorArgb(argb) }
    }

    fun setOcrEngine(choice: OcrEngineChoice) {
        val resolved = OcrEngines.resolve(appContext, choice)
        viewModelScope.launch { repo.settings.setOcrEngine(resolved) }
    }

    /** Active PaddleOCR model info (bundled or validated custom import). */
    private val modelInfoState = MutableStateFlow<PaddleModelInfo?>(null)
    val modelInfo: StateFlow<PaddleModelInfo?> = modelInfoState

    private val importingModelState = MutableStateFlow(false)
    val importingModel: StateFlow<Boolean> = importingModelState

    /** Active replaceable semantic model (bundled or validated custom import). */
    private val clipModelInfoState = MutableStateFlow<ClipModelInfo?>(null)
    val clipModelInfo: StateFlow<ClipModelInfo?> = clipModelInfoState

    private val clipImportingState = MutableStateFlow(false)
    val clipImporting: StateFlow<Boolean> = clipImportingState

    /** Optional imported YOLO detector; null means object search is off. */
    private val yoloModelInfoState = MutableStateFlow<YoloModelInfo?>(null)
    val yoloModelInfo: StateFlow<YoloModelInfo?> = yoloModelInfoState

    private val yoloImportingState = MutableStateFlow(false)
    val yoloImporting: StateFlow<Boolean> = yoloImportingState

    init {
        refreshPaddleModelInfo()
        refreshClipModelInfo()
        refreshYoloModelInfo()
    }

    private fun refreshPaddleModelInfo() {
        viewModelScope.launch {
            modelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { PaddleModelStore.activeInfo(appContext) }.getOrNull()
            }
        }
    }

    /** Validate and install a user-supplied PaddleOCR model bundle zip. */
    fun importPaddleModel(uri: Uri) {
        if (importingModelState.value) return
        importingModelState.value = true
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    PaddleModelStore.importZip(appContext, uri)
                }
                modelInfoState.value = info
                notify(R.string.settings_paddle_model_import_done, listOf(info.label))
            } catch (e: Exception) {
                modelInfoState.value = withContext(Dispatchers.IO) {
                    runCatching { PaddleModelStore.activeInfo(appContext) }.getOrNull()
                }
                notify(
                    R.string.settings_paddle_model_import_failed,
                    listOf(e.message ?: e.javaClass.simpleName),
                )
            } finally {
                importingModelState.value = false
            }
        }
    }

    private fun refreshClipModelInfo() {
        viewModelScope.launch {
            clipModelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { ClipModelStore.activeInfo(appContext) }.getOrNull()
            }
        }
    }

    private fun refreshYoloModelInfo() {
        viewModelScope.launch {
            yoloModelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { YoloModelStore.activeInfo(appContext) }.getOrNull()
            }
        }
    }

    /** Validate and install a user-supplied MobileCLIP bundle (image.onnx, text.onnx, tokenizer.json). */
    fun importClipModel(uri: Uri) {
        if (clipImportingState.value) return
        clipImportingState.value = true
        viewModelScope.launch {
            try {
                EmbeddingIndexWorker.cancelAndAwait(appContext)
                val info = withContext(Dispatchers.IO) {
                    val imported = ClipModelStore.importZip(appContext, uri)
                    Container.embeddingEngine.close()
                    imported
                }
                clipModelInfoState.value = info
                EmbeddingIndexWorker.enqueueReplace(appContext)
                notify(R.string.settings_clip_model_import_done, listOf(info.label))
            } catch (e: Exception) {
                clipModelInfoState.value = withContext(Dispatchers.IO) {
                    runCatching { ClipModelStore.activeInfo(appContext) }.getOrNull()
                }
                notify(
                    R.string.settings_clip_model_import_failed,
                    listOf(e.message ?: e.javaClass.simpleName),
                )
            } finally {
                clipImportingState.value = false
            }
        }
    }

    /** Remove the custom semantic model and rebuild the index with bundled MobileCLIP. */
    fun resetClipModel() {
        viewModelScope.launch {
            EmbeddingIndexWorker.cancelAndAwait(appContext)
            withContext(Dispatchers.IO) {
                ClipModelStore.reset(appContext)
                Container.embeddingEngine.close()
            }
            clipModelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { ClipModelStore.activeInfo(appContext) }.getOrNull()
            }
            EmbeddingIndexWorker.enqueueReplace(appContext)
            notify(R.string.settings_clip_model_reset_done)
        }
    }

    /** Validate and install a user-supplied YOLO detector (yolo.onnx, labels.txt). */
    fun importYoloModel(uri: Uri) {
        if (yoloImportingState.value) return
        yoloImportingState.value = true
        viewModelScope.launch {
            try {
                ObjectIndexWorker.cancel(appContext)
                val info = withContext(Dispatchers.IO) {
                    YoloModelStore.importZip(appContext, uri)
                }
                Container.yoloDetector.close()
                withContext(Dispatchers.IO) { Container.objectPipeline.clearIndex() }
                yoloModelInfoState.value = info
                val eligibility = repo.objectEligibility()
                val pending = runCatching {
                    withContext(Dispatchers.IO) { Container.objectPipeline.pendingCount() }
                }.getOrDefault(0)
                when {
                    eligibility.needsOcr > 0 -> {
                        ObjectIndexWorker.cancel(appContext)
                        notify(
                            R.string.settings_yolo_model_import_done_ocr,
                            listOf(info.label, Format.count(eligibility.needsOcr)),
                        )
                    }
                    pending > 0 -> {
                        ObjectIndexWorker.enqueueReplace(appContext)
                        notify(R.string.settings_yolo_model_import_done, listOf(info.label))
                    }
                    else -> {
                        ObjectIndexWorker.cancel(appContext)
                        notify(R.string.settings_yolo_model_import_done, listOf(info.label))
                    }
                }
            } catch (e: Exception) {
                yoloModelInfoState.value = withContext(Dispatchers.IO) {
                    runCatching { YoloModelStore.activeInfo(appContext) }.getOrNull()
                }
                notify(
                    R.string.settings_yolo_model_import_failed,
                    listOf(e.message ?: e.javaClass.simpleName),
                )
            } finally {
                yoloImportingState.value = false
            }
        }
    }

    /** Remove the imported YOLO detector and its object index. */
    fun resetYoloModel() {
        viewModelScope.launch {
            ObjectIndexWorker.cancel(appContext)
            withContext(Dispatchers.IO) { YoloModelStore.reset(appContext) }
            Container.yoloDetector.close()
            withContext(Dispatchers.IO) { Container.objectPipeline.clearIndex() }
            yoloModelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { YoloModelStore.activeInfo(appContext) }.getOrNull()
            }
            notify(R.string.settings_yolo_model_reset_done)
        }
    }

    /** Queue or resume background object detection for photos pending a scan. */
    fun startObjectIndexing() {
        viewModelScope.launch {
            val pipeline = Container.objectPipeline
            if (!pipeline.isAvailable()) return@launch
            val eligibility = runCatching { repo.objectEligibility() }
                .getOrDefault(ObjectEligibilitySummary())
            val pending = runCatching { pipeline.pendingCount() }.getOrDefault(0)
            if (pending > 0) {
                ObjectIndexWorker.enqueue(appContext)
                if (eligibility.needsOcr > 0) {
                    notify(
                        R.string.settings_yolo_start_skipping_ocr,
                        listOf(Format.count(eligibility.needsOcr)),
                    )
                }
                return@launch
            }
            when {
                eligibility.needsOcr > 0 -> notify(
                    R.string.settings_yolo_ocr_first,
                    listOf(Format.count(eligibility.needsOcr)),
                )
                !eligibility.canStartAutomatic -> notify(R.string.settings_yolo_no_eligible)
                else -> notify(R.string.settings_yolo_all_indexed)
            }
        }
    }

    /** Queue missing/failed OCR for photos needed by automatic object detection. */
    fun runOcrForObjects() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { repo.requeueFailedOcr() } }
            OcrScanWorker.enqueue(appContext)
            notify(R.string.settings_yolo_ocr_started)
        }
    }

    /** Stop a running object-index scan from Settings. */
    fun cancelObjectIndexing() {
        ObjectIndexWorker.cancel(appContext)
        viewModelScope.launch { repo.settings.setPendingObjectScanTotal(0) }
    }

    /** Remove the custom model and fall back to the bundled PP-OCRv6 tiny set. */
    fun resetPaddleModel() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { PaddleModelStore.reset(appContext) }
            modelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { PaddleModelStore.activeInfo(appContext) }.getOrNull()
            }
            notify(R.string.settings_paddle_model_reset_done)
        }
    }

    /** Restore all advanced settings to factory defaults. */
    fun restoreDefaults() {
        viewModelScope.launch {
            EmbeddingIndexWorker.cancelAndAwait(appContext)
            ObjectIndexWorker.cancel(appContext)
            repo.settings.setOcrEngine(OcrEngineChoice.DEFAULT)
            repo.settings.setLongPressSelect(true)
            repo.settings.setSelectionDragHintEnabled(true)
            repo.settings.setResultLimit(ResultLimit.DEFAULT)
            repo.settings.setSearchFileNameEnabled(false)
            repo.settings.setSearchFileNameSizeSp(SearchFileNameDisplay.DEFAULT_SIZE_SP)
            repo.settings.setSearchFileNameColorArgb(SearchFileNameDisplay.DEFAULT_COLOR_ARGB)
            repo.settings.setOcrBatteryGateEnabled(true)
            repo.settings.setCompressionTargetKb(100)
            repo.settings.setDockTransparencyPercent(50)
            repo.settings.setDockItemStyle(DockItemStyle.ICON_AND_LABEL)
            Container.orientation.set(AppOrientation.DEFAULT)
            withContext(Dispatchers.IO) {
                PaddleModelStore.reset(appContext)
                ClipModelStore.reset(appContext)
                YoloModelStore.reset(appContext)
                Container.objectPipeline.clearIndex()
                Container.embeddingEngine.close()
                Container.yoloDetector.close()
            }
            modelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { PaddleModelStore.activeInfo(appContext) }.getOrNull()
            }
            clipModelInfoState.value = withContext(Dispatchers.IO) {
                runCatching { ClipModelStore.activeInfo(appContext) }.getOrNull()
            }
            yoloModelInfoState.value = null
            EmbeddingIndexWorker.enqueueReplace(appContext)
            notify(R.string.settings_restore_defaults_done)
        }
    }

    private fun notify(resId: Int, args: List<Any> = emptyList()) {
        syncMessage.post(resId to args)
        syncUi.value = syncUi.value.copy(banner = syncMessage.value)
    }

    /** Queue every gallery photo for OCR again with the chosen engine (or default). */
    fun reOcrAll(engine: OcrEngineChoice? = null) {
        viewModelScope.launch {
            repo.resetOcrForRescan()
            OcrScanWorker.enqueue(appContext, engine)
        }
    }

    fun rebuildEmbeddingIndex() {
        viewModelScope.launch {
            repo.clearEmbeddingIndex()
            // Explicit rebuild must stop any old pass and start immediately
            // rather than keeping a backed-off/queued request.
            EmbeddingIndexWorker.enqueueReplace(getApplication())
        }
    }

    /** Persist the language and apply it immediately in-process (no recreate). */
    fun setLanguage(selection: AppLanguage) {
        LocaleManager.setLanguage(appContext, selection)
        language.value = selection.tag
    }

    fun setThemeStyle(styleKey: String) {
        viewModelScope.launch { repo.settings.setThemeStyle(styleKey) }
    }

    /** Persist the orientation lock; MainActivity applies it via the shared flow. */
    fun setOrientation(orientation: AppOrientation) {
        Container.orientation.set(orientation)
    }

    fun setDockTransparencyPercent(percent: Int) {
        viewModelScope.launch { repo.settings.setDockTransparencyPercent(percent) }
    }

    fun setDockItemStyle(style: DockItemStyle) {
        viewModelScope.launch { repo.settings.setDockItemStyle(style) }
    }

    /** The media-management page has no result callback; re-check on resume. */
    fun refreshManageMedia() {
        manageMediaGranted.value = MediaManageAccess.isGranted(appContext)
    }

    /** Incremental sync: skips rows already indexed. */
    fun syncNow() = runSync(full = false)

    /** Strong refresh: resets the checkpoint and reindexes everything. */
    fun fullRescan() = runSync(full = true)

    private fun runSync(full: Boolean) {
        if (syncUi.value.running) return
        viewModelScope.launch {
            syncUi.value = syncUi.value.copy(running = true)
            try {
                val result = if (full) repo.fullRescan() else repo.syncMediaStore()
                syncMessage.post(
                    com.pocketgallery.R.string.sync_done to
                        listOf<Any>(result.inserted, result.updated, result.deleted),
                )
                syncUi.value = SyncUi(running = false, banner = syncMessage.value)
            } catch (e: Exception) {
                syncMessage.post(
                    com.pocketgallery.R.string.sync_failed to listOf<Any>(e.message ?: "?"),
                )
                syncUi.value = SyncUi(running = false, banner = syncMessage.value)
            }
        }
    }

    /** UI consumed the banner → re-entering Settings shows nothing. */
    fun consumeSyncMessage() {
        syncMessage.consume()
        syncUi.value = syncUi.value.copy(banner = null)
    }
}
