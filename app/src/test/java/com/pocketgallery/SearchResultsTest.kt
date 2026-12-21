package com.pocketgallery

import com.pocketgallery.ui.search.SearchResults
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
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

    @Test
    fun `index changes refresh an active query with new results`() = runTest {
        val query = MutableStateFlow("")
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var version = 1
        val flow = SearchResults.flow(
            query,
            debounceMs = 100,
            indexChanges = changes,
            refreshMs = 100,
            blank = { emptyList<Int>() },
        ) { listOf(version) }
        val collected = mutableListOf<List<Int>>()
        val job = launch { flow.toList(collected) }

        query.value = "cat"
        advanceTimeBy(150) // initial search resolved
        assertEquals(listOf(listOf(1)), collected)

        version = 2
        changes.emit(Unit)
        advanceTimeBy(150)

        assertEquals(listOf(listOf(1), listOf(2)), collected)
        job.cancel()
    }

    @Test
    fun `bursts of index changes are coalesced into one refresh`() = runTest {
        val query = MutableStateFlow("cat")
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var searches = 0
        val flow = SearchResults.flow(
            query,
            debounceMs = 100,
            indexChanges = changes,
            refreshMs = 100,
            blank = { emptyList<Int>() },
        ) {
            searches++
            listOf(searches)
        }
        val job = launch { flow.toList(mutableListOf()) }

        advanceTimeBy(150)
        assertEquals(1, searches)

        repeat(5) { changes.emit(Unit) }
        advanceTimeBy(100)
        assertEquals(2, searches) // one coalesced refresh

        advanceTimeBy(200)
        assertEquals(2, searches) // no further refreshes without new changes
        job.cancel()
    }

    @Test
    fun `blank queries ignore index changes`() = runTest {
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var searches = 0
        val flow = SearchResults.flow(
            MutableStateFlow(""),
            debounceMs = 10,
            indexChanges = changes,
            refreshMs = 50,
            blank = { emptyList<Int>() },
        ) {
            searches++
            listOf(1)
        }
        val job = launch { flow.toList(mutableListOf()) }

        changes.emit(Unit)
        advanceTimeBy(200)

        assertEquals(0, searches)
        job.cancel()
    }

    @Test
    fun `transient search failure keeps the stream alive for the next refresh`() = runTest {
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var busy = true
        val flow = SearchResults.flow(
            MutableStateFlow("cat"),
            debounceMs = 10,
            indexChanges = changes,
            refreshMs = 50,
            blank = { emptyList<String>() },
        ) {
            if (busy) throw IllegalStateException("database busy")
            listOf("ok")
        }
        val collected = mutableListOf<List<String>>()
        val job = launch { flow.toList(collected) }

        advanceTimeBy(30) // initial search fails, nothing emitted
        assertEquals(emptyList<List<String>>(), collected)

        busy = false
        changes.emit(Unit)
        advanceTimeBy(100)

        assertEquals(listOf(listOf("ok")), collected)
        job.cancel()
    }
}
