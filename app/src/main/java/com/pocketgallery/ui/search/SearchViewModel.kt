package com.pocketgallery.ui.search

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pocketgallery.Container
import com.pocketgallery.data.GalleryRepository.FusedSearchResults
import com.pocketgallery.data.settings.GridDensity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** Debounced search: fused semantic (CLIP) + OCR/filename/album FTS. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = Container.repository
    private val query = MutableStateFlow("")

    val queryText: StateFlow<String> = query

    /** Exact (text/filename/album) hits and semantic-only hits, kept apart. */
    val results: StateFlow<FusedSearchResults> = SearchResults.flow(
        query,
        blank = { FusedSearchResults() },
    ) { q ->
        repo.searchFused(q)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FusedSearchResults())

    val gridColumns: StateFlow<Int> = repo.settings.gridColumns
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GridDensity.LEVELS.first())

    fun setQuery(text: String) {
        query.value = text
    }

    /** Session teardown: a fresh visit never shows the previous search. */
    fun reset() {
        query.value = ""
    }
}
