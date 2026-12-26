package com.pocketgallery

import com.pocketgallery.ui.search.SearchPhase
import com.pocketgallery.ui.search.SearchSnapshot
import com.pocketgallery.ui.search.searchPhase
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchPhaseTest {

    private fun phase(query: String, snapshot: SearchSnapshot<List<Int>>) =
        searchPhase(query, snapshot) { it.isEmpty() }

    @Test
    fun `blank input is idle even while another query is still loading`() {
        assertEquals(
            SearchPhase.Idle,
            phase("", SearchSnapshot("cat", listOf(1), loading = true)),
        )
    }

    @Test
    fun `loading snapshot with empty results is still loading never empty`() {
        assertEquals(
            SearchPhase.Loading,
            phase("cat", SearchSnapshot("cat", emptyList(), loading = true)),
        )
    }

    @Test
    fun `snapshot for an older query is treated as loading for the new input`() {
        assertEquals(
            SearchPhase.Loading,
            phase("cats", SearchSnapshot("cat", emptyList(), loading = false)),
        )
        assertEquals(
            SearchPhase.Loading,
            phase("cats", SearchSnapshot("cat", listOf(1), loading = false)),
        )
    }

    @Test
    fun `only a settled matching empty snapshot is empty`() {
        assertEquals(
            SearchPhase.Empty,
            phase("cat", SearchSnapshot("cat", emptyList(), loading = false)),
        )
    }

    @Test
    fun `settled matching results are shown`() {
        assertEquals(
            SearchPhase.Results,
            phase("cat", SearchSnapshot("cat", listOf(1, 2), loading = false)),
        )
    }
}
