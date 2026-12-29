package com.pocketgallery.ui.search

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pocketgallery.Container
import com.pocketgallery.data.GalleryRepository.FusedSearchResults
import com.pocketgallery.data.settings.GridDensity
import com.pocketgallery.data.settings.SearchFileNameDisplay
import com.pocketgallery.detection.ObjectIndexWorker
import com.pocketgallery.embedding.EmbeddingIndexWorker
import com.pocketgallery.ocr.OcrScanWorker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Debounced search: fused semantic (CLIP) + OCR/filename/album FTS. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository
    private val workManager = WorkManager.getInstance(app)
    private val query = MutableStateFlow("")

    val queryText: StateFlow<String> = query

    /** Latest five queries the user ran, newest first. */
    val history: StateFlow<List<String>> = repo.settings.searchHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /**
     * Exact (text/filename/album) hits and semantic-only hits, kept apart,
     * together with which query they belong to and whether that query is still
     * pending. Index writes refresh the active query so results appear and
     * grow while sync, OCR or embedding indexing is still running.
     */
    val search: StateFlow<SearchSnapshot<FusedSearchResults>> = SearchResults.snapshots(
        query = query,
        indexChanges = repo.observeSearchIndexChanges(),
        blank = { FusedSearchResults() },
    ) { q ->
        repo.searchFused(q)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SearchSnapshot("", FusedSearchResults(), loading = false),
    )

    private fun workActive(uniqueWork: String): Flow<Boolean> =
        workManager.getWorkInfosForUniqueWorkFlow(uniqueWork).map { infos ->
            infos.any {
                it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED
            }
        }

    /** Which indexing jobs are active right now (drives the search notice). */
    val indexing: StateFlow<SearchIndexing> = combine(
        repo.syncing,
        workActive(OcrScanWorker.UNIQUE_WORK),
        workActive(EmbeddingIndexWorker.UNIQUE_WORK),
        workActive(ObjectIndexWorker.UNIQUE_WORK),
    ) { syncing, ocr, embedding, objects ->
        SearchIndexing(syncing = syncing, ocr = ocr, embedding = embedding, objects = objects)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchIndexing())

    val gridColumns: StateFlow<Int> = repo.settings.gridColumns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridDensity.LEVELS.first())

    /** Advanced filename overlay for search result thumbnails and opened photos. */
    val fileNameDisplay: StateFlow<SearchFileNameDisplay> = repo.settings.searchFileNameDisplay
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchFileNameDisplay())

    fun setQuery(text: String) {
        query.value = text
    }

    /** Persist the current query as a recent search (IME search / opening a hit). */
    fun recordQuery() {
        val text = query.value
        viewModelScope.launch { repo.settings.addSearchQuery(text) }
    }

    fun removeHistoryQuery(text: String) {
        viewModelScope.launch { repo.settings.removeSearchQuery(text) }
    }

    fun clearHistory() {
        viewModelScope.launch { repo.settings.clearSearchHistory() }
    }

    /** Session teardown: a fresh visit never shows the previous search. */
    fun reset() {
        query.value = ""
    }
}
