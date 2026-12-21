package com.pocketgallery.ui.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * Search results contract: blank queries never hit the index (and clear the
 * previous results immediately), real queries are debounced, and index writes
 * refresh an active query so results stay live while indexing is ongoing.
 * Extracted pure so the behaviour is unit-testable.
 */
object SearchResults {

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    fun <T> flow(
        query: Flow<String>,
        debounceMs: Long = 250,
        /**
         * Signals that the search index changed (sync, OCR, embeddings).
         * Bursts are coalesced to one refresh per [refreshMs] so continuous
         * indexing still refreshes periodically instead of starving, and a
         * refresh never cancels an in-flight search.
         */
        indexChanges: Flow<*> = emptyFlow<Unit>(),
        refreshMs: Long = 1_000,
        /** Result shown for a blank query, typically an empty value. */
        blank: () -> T,
        search: suspend (String) -> T,
    ): Flow<T> = query
        .debounce(debounceMs)
        .flatMapLatest { q ->
            if (q.isBlank()) {
                flowOf(blank())
            } else {
                channelFlow {
                    // Conflated queue: changes arriving during a search collapse
                    // into a single follow-up refresh instead of cancelling the
                    // running one. The initial trigger runs the query once.
                    val triggers = Channel<Unit>(Channel.CONFLATED)
                    triggers.trySend(Unit)
                    val watcher = launch {
                        indexChanges.sample(refreshMs).collect {
                            triggers.trySend(Unit)
                        }
                    }
                    try {
                        for (unused in triggers) {
                            try {
                                send(search(q))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                // Keep the previous results while the database is
                                // busy; the next trigger or index change retries.
                            }
                        }
                    } finally {
                        watcher.cancel()
                        triggers.close()
                    }
                }
            }
        }
}
