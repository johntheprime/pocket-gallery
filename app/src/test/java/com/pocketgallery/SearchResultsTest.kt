package com.pocketgallery

import com.pocketgallery.ui.search.SearchResults
import com.pocketgallery.ui.search.SearchSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchResultsTest {

    @Test
    fun `pending query is marked loading before debounce and never settles empty first`() = runTest {
        var searches = 0
        val query = MutableStateFlow("img")
        val flow = SearchResults.snapshots(
            query,
            debounceMs = 100,
            blank = { emptyList<Long>() },
        ) {
            searches++
            listOf(1L, 2L)
        }
        val collected = mutableListOf<SearchSnapshot<List<Long>>>()
        val job = launch { flow.toList(collected) }

        advanceTimeBy(10) // still inside debounce
        assertEquals(listOf(SearchSnapshot("img", emptyList<Long>(), loading = true)), collected)
        assertEquals(0, searches)

        advanceTimeBy(140)
        assertEquals(1, searches)
        assertEquals(
            listOf(
                SearchSnapshot("img", emptyList<Long>(), loading = true),
                SearchSnapshot("img", listOf(1L, 2L), loading = false),
            ),
            collected,
        )
        job.cancel()
    }

    @Test
    fun `blank query clears results immediately without touching the index`() = runTest {
        var searches = 0
        val query = MutableStateFlow("img")
        val flow = SearchResults.snapshots(
            query,
            debounceMs = 100,
            blank = { emptyList<Long>() },
        ) {
            searches++
            listOf(1L, 2L)
        }
        val collected = mutableListOf<SearchSnapshot<List<Long>>>()
        val job = launch { flow.toList(collected) }

        advanceTimeBy(150) // "img" resolved
        query.value = ""   // user leaves / clears
        advanceTimeBy(1)   // no debounce for clearing
        assertEquals(SearchSnapshot("", emptyList<Long>(), loading = false), collected.last())
        query.value = "   "
        advanceTimeBy(1)

        assertEquals(1, searches) // only the first query searched
        // The blank query must surface an idle, settled snapshot, never the stale ones.
        assertFalse(collected.last().loading)
        assertEquals(emptyList<Long>(), collected.last().results)
        assertTrue(collected.any { it.query == "img" && it.loading })
        job.cancel()
    }

    @Test
    fun `real queries are debounced and passed through`() = runTest {
        val query = MutableStateFlow("")
        val searched = mutableListOf<String>()
        val flow = SearchResults.snapshots(
            query,
            debounceMs = 100,
            blank = { emptyList<Long>() },
        ) { q ->
            searched += q
            listOf(q.length.toLong())
        }
        val collected = mutableListOf<SearchSnapshot<List<Long>>>()
        val job = launch { flow.toList(collected) }

        query.value = "a"
        advanceTimeBy(40)
        query.value = "ab"
        advanceTimeBy(40)
        query.value = "abc"
        advanceTimeBy(150)

        assertEquals(listOf("abc"), searched)
        assertEquals(SearchSnapshot("abc", listOf(3L), loading = false), collected.last())
        // The loading signal for the final query came before its result.
        val loadingIndex = collected.indexOfLast { it.query == "abc" && it.loading }
        val resultIndex = collected.indexOfLast { it.query == "abc" && !it.loading }
        assertTrue(loadingIndex in 0 until resultIndex)
        job.cancel()
    }

    @Test
    fun `index changes refresh an active query silently`() = runTest {
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var version = 1
        val flow = SearchResults.snapshots(
            MutableStateFlow("cat"),
            debounceMs = 100,
            indexChanges = changes,
            refreshMs = 100,
            blank = { emptyList<Int>() },
        ) { listOf(version) }
        val collected = mutableListOf<SearchSnapshot<List<Int>>>()
        val job = launch { flow.toList(collected) }

        advanceTimeBy(150) // initial search resolved
        assertEquals(
            listOf(
                SearchSnapshot("cat", emptyList<Int>(), loading = true),
                SearchSnapshot("cat", listOf(1), loading = false),
            ),
            collected,
        )

        version = 2
        changes.emit(Unit)
        advanceTimeBy(150)

        assertEquals(SearchSnapshot("cat", listOf(2), loading = false), collected.last())
        // A background refresh updates results in place, without a loading flash.
        assertFalse(collected.drop(2).any { it.loading })
        job.cancel()
    }

    @Test
    fun `bursts of index changes are coalesced into one refresh`() = runTest {
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var searches = 0
        val flow = SearchResults.snapshots(
            MutableStateFlow("cat"),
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
        val flow = SearchResults.snapshots(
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
    fun `transient failure settles once and keeps the stream alive for the next refresh`() = runTest {
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var busy = true
        val flow = SearchResults.snapshots(
            MutableStateFlow("cat"),
            debounceMs = 10,
            indexChanges = changes,
            refreshMs = 50,
            blank = { emptyList<String>() },
        ) {
            if (busy) throw IllegalStateException("database busy")
            listOf("ok")
        }
        val collected = mutableListOf<SearchSnapshot<List<String>>>()
        val job = launch { flow.toList(collected) }

        advanceTimeBy(30) // initial search fails, settles so the UI cannot spin forever
        assertEquals(
            listOf(
                SearchSnapshot("cat", emptyList<String>(), loading = true),
                SearchSnapshot("cat", emptyList<String>(), loading = false),
            ),
            collected,
        )

        busy = false
        changes.emit(Unit)
        advanceTimeBy(100)

        assertEquals(SearchSnapshot("cat", listOf("ok"), loading = false), collected.last())
        job.cancel()
    }
}
