package com.pocketgallery

import com.pocketgallery.ui.search.SearchResults
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchResultsTest {

    @Test
    fun `blank query clears results without touching the index`() = runTest {
        var searches = 0
        val query = MutableStateFlow("img")
        val flow = SearchResults.flow(
            query,
            debounceMs = 100,
            blank = { emptyList() },
        ) {
            searches++
            listOf(1L, 2L)
        }
        val collected = mutableListOf<List<Long>>()
        val job = launch { flow.toList(collected) }

        advanceTimeBy(150) // "img" resolved
        query.value = ""   // user leaves / clears
        advanceTimeBy(150)
        query.value = "   "
        advanceTimeBy(150)

        assertEquals(1, searches) // only the first query searched
        // The blank query must surface empty results, never the stale ones.
        assertEquals(emptyList<Long>(), flow.first())
        job.cancel()
    }

    @Test
    fun `real queries are debounced and passed through`() = runTest {
        val query = MutableStateFlow("")
        val flow = SearchResults.flow(
            query,
            debounceMs = 100,
            blank = { emptyList() },
        ) { q ->
            listOf(q.length.toLong())
        }
        val collected = mutableListOf<List<Long>>()
        val job = launch { flow.toList(collected) }

        query.value = "abc"
        advanceTimeBy(150)

        assertEquals(listOf(listOf(3L)), collected)
        job.cancel()
    }
}
