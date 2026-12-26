package com.pocketgallery.ui.search

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * One observation of the search pipeline: which query [results] belong to and
 * whether that query is still being processed. Consumers must use this to
 * distinguish "pending" from "settled empty" and to ignore results that belong
 * to an older query.
 */
data class SearchSnapshot<T>(
    val query: String,
    val results: T,
    val loading: Boolean,
)

/** What the search screen should render for the current input. */
enum class SearchPhase { Idle, Loading, Results, Empty }

/**
 * Phase policy for the search screen. Unknown is never empty: a query stays in
 * [SearchPhase.Loading] while its snapshot is in flight or still belongs to an
 * earlier query, and only reaches [SearchPhase.Empty] once the settled snapshot
 * for the exact current query has no results.
 */
fun <T> searchPhase(
    query: String,
    snapshot: SearchSnapshot<T>,
    isEmpty: (T) -> Boolean,
): SearchPhase = when {
    query.isBlank() -> SearchPhase.Idle
    snapshot.loading || snapshot.query != query -> SearchPhase.Loading
    isEmpty(snapshot.results) -> SearchPhase.Empty
    else -> SearchPhase.Results
}

/**
 * Search pipeline contract: blank queries never hit the index and settle
 * immediately; real queries emit a loading snapshot right away, are debounced,
 * then settle with results; index writes refresh an active query silently so
 * results stay live while indexing is ongoing. Extracted pure so the
 * behaviour is unit-testable.
 */
object SearchResults {

    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    fun <T> snapshots(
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
    ): Flow<SearchSnapshot<T>> = query.flatMapLatest { q ->
        channelFlow {
            if (q.isBlank()) {
                send(SearchSnapshot(q, blank(), loading = false))
                return@channelFlow
            }
            // Pending work is signalled immediately, before the debounce wait,
            // so the UI never mistakes "not looked yet" for "nothing found".
            send(SearchSnapshot(q, blank(), loading = true))
            delay(debounceMs)
            // Conflated queue: changes arriving during a search collapse into
            // a single follow-up refresh instead of cancelling the running one.
            // The initial trigger runs the query once.
            val triggers = Channel<Unit>(Channel.CONFLATED)
            triggers.trySend(Unit)
            val watcher = launch {
                indexChanges.sample(refreshMs).collect {
                    triggers.trySend(Unit)
                }
            }
            var settled = false
            try {
                for (unused in triggers) {
                    try {
                        val fresh = search(q)
                        settled = true
                        // Background index refreshes update in place without
                        // flipping the screen back to a loading state.
                        send(SearchSnapshot(q, fresh, loading = false))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Keep the previous results while the database is busy;
                        // the next trigger or index change retries. If nothing
                        // settled yet, still leave the loading state so the UI
                        // cannot spin forever.
                        if (!settled) {
                            settled = true
                            send(SearchSnapshot(q, blank(), loading = false))
                        }
                    }
                }
            } finally {
                watcher.cancel()
                triggers.close()
            }
        }
    }
}
