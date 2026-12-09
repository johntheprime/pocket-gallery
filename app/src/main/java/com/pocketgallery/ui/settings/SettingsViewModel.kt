package com.pocketgallery.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.BuildConfig
import com.pocketgallery.Container
import com.pocketgallery.data.media.Blocklist
import com.pocketgallery.data.media.MediaManageAccess
import com.pocketgallery.data.settings.AppLanguage
import com.pocketgallery.data.settings.AutomationSettings
import com.pocketgallery.data.settings.CompressionSettings
import com.pocketgallery.data.settings.LanguageStore
import com.pocketgallery.data.settings.ViewerAction
import com.pocketgallery.data.rules.AutoCompressScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository
    private val appContext = app.applicationContext

    data class UiState(
        val blocklist: List<String> = emptyList(),
        val blocklistInput: String = "",
        val blocklistError: Boolean = false,
        val compression: CompressionSettings = CompressionSettings(),
        val automation: AutomationSettings = AutomationSettings(),
        val viewerActionOrder: List<ViewerAction> = ViewerAction.DEFAULT_ORDER,
        val similarMinScorePercent: Int = 78,
        val manageMediaGranted: Boolean = false,
        val languageTag: String = "",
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
    private val manageMediaGranted =
        MutableStateFlow(MediaManageAccess.isGranted(appContext))
    private val languageStore = LanguageStore(appContext)
    private val language = MutableStateFlow(languageStore.tag)

    val state: StateFlow<UiState> = combine(
        repo.observeBlocklist(), input, error, repo.settings.compression,
        combine(
            manageMediaGranted,
            language,
            repo.settings.automation,
            repo.settings.viewerActionOrder,
            repo.settings.similarMinScorePercent,
        ) { granted, tag, automation, order, similarMinScorePercent ->
            Toggles(granted, tag, automation, order, similarMinScorePercent)
        },
    ) { blocklist, text, err, compression, toggles ->
        UiState(
            blocklist = blocklist.sorted(),
            blocklistInput = text,
            blocklistError = err,
            compression = compression,
            automation = toggles.automation,
            viewerActionOrder = toggles.viewerActionOrder,
            similarMinScorePercent = toggles.similarMinScorePercent,
            manageMediaGranted = toggles.manageMediaGranted,
            languageTag = toggles.languageTag,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private data class Toggles(
        val manageMediaGranted: Boolean,
        val languageTag: String,
        val automation: AutomationSettings,
        val viewerActionOrder: List<ViewerAction>,
        val similarMinScorePercent: Int,
    )

    data class SyncUi(
        val running: Boolean = false,
        /** Non-null → a result banner to show exactly once, then consume. */
        val banner: com.pocketgallery.ui.common.OneShotMessage.Banner<Pair<Int, List<Any>>>? = null,
    )

    private val syncMessage = com.pocketgallery.ui.common.OneShotMessage<Pair<Int, List<Any>>>()
    private val syncUi = MutableStateFlow(SyncUi())
    val sync: StateFlow<SyncUi> = syncUi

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

    /** Move one viewer action one slot up or down and persist the new order. */
    fun moveViewerAction(action: ViewerAction, towardEnd: Boolean) {
        viewModelScope.launch {
            val order = ViewerAction.move(
                repo.settings.viewerActionOrder.first(),
                action,
                towardEnd,
            )
            repo.settings.setViewerActionOrder(order)
        }
    }

    fun setAutoOcr(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setAutoOcr(enabled) }
    }

    fun setAutoEmbedIndex(enabled: Boolean) {
        viewModelScope.launch { repo.settings.setAutoEmbedIndex(enabled) }
    }

    fun rebuildEmbeddingIndex() {
        viewModelScope.launch {
            repo.clearEmbeddingIndex()
            com.pocketgallery.embedding.EmbeddingIndexWorker.enqueue(getApplication())
        }
    }

    fun setSimilarMinScorePercent(percent: Int) {
        viewModelScope.launch { repo.settings.setSimilarMinScorePercent(percent) }
    }

    fun setAutoCompress(enabled: Boolean) {
        viewModelScope.launch {
            repo.settings.setAutoCompress(enabled)
            AutoCompressScheduler.apply(appContext)
        }
    }

    fun setAutoCompressIntervalDays(days: Int) {
        viewModelScope.launch {
            repo.settings.setAutoCompressIntervalDays(days)
            AutoCompressScheduler.apply(appContext)
        }
    }

    /** Run one compression pass now, even when the schedule is off. */
    fun runAutoCompressNow() {
        AutoCompressScheduler.runNow(appContext)
    }

    /** Persist the language; the screen recreates the Activity to apply it. */
    fun setLanguage(selection: AppLanguage) {
        languageStore.set(selection)
        language.value = selection.tag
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
                syncUi.value = SyncUi(
                    running = false,
                    banner = syncMessage.value,
                )
            } catch (e: Exception) {
                syncMessage.post(
                    com.pocketgallery.R.string.sync_failed to listOf<Any>(e.message ?: "?"),
                )
                syncUi.value = SyncUi(
                    running = false,
                    banner = syncMessage.value,
                )
            }
        }
    }

    /** UI consumed the banner → re-entering Settings shows nothing. */
    fun consumeSyncMessage() {
        syncMessage.consume()
        syncUi.value = syncUi.value.copy(banner = null)
    }
}
