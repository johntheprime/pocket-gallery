package com.pocketgallery.ui.search

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

/**
 * Search results contract: blank queries never hit the index (and clear the
 * previous results immediately), real queries are debounced. Extracted pure so
 * the "search clears every time" behaviour is unit-testable.
 */
object SearchResults {

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    fun <T> flow(
        query: Flow<String>,
        debounceMs: Long = 250,
        /** Result shown for a blank query, typically an empty value. */
        blank: () -> T,
        search: suspend (String) -> T,
    ): Flow<T> = query
        .debounce(debounceMs)
        .flatMapLatest { q ->
            if (q.isBlank()) flowOf(blank()) else flow { emit(search(q)) }
        }
}
