package com.pocketgallery

import com.pocketgallery.data.search.SearchHistory
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {

    @Test
    fun `new queries go to the front`() {
        assertEquals(
            listOf("c", "b", "a"),
            SearchHistory.add(listOf("b", "a"), "c"),
        )
    }

    @Test
    fun `re-running a query moves it to the front without duplicating`() {
        assertEquals(
            listOf("b", "a", "c"),
            SearchHistory.add(listOf("a", "b", "c"), "b"),
        )
    }

    @Test
    fun `dedupe ignores case and surrounding space`() {
        assertEquals(
            listOf("SUNSET", "dog"),
            SearchHistory.add(listOf("sunset", "dog"), "  SUNSET  "),
        )
    }

    @Test
    fun `only the latest five are kept`() {
        val existing = listOf("5", "4", "3", "2", "1")
        assertEquals(
            listOf("6", "5", "4", "3", "2"),
            SearchHistory.add(existing, "6"),
        )
    }

    @Test
    fun `blank queries are ignored`() {
        val existing = listOf("dog", "cat")
        assertEquals(existing, SearchHistory.add(existing, "   "))
        assertEquals(emptyList<String>(), SearchHistory.add(emptyList(), ""))
    }

    @Test
    fun `remove drops exactly one entry`() {
        assertEquals(
            listOf("dog", "cat"),
            SearchHistory.remove(listOf("dog", "bird", "cat"), "bird"),
        )
        assertEquals(
            listOf("dog"),
            SearchHistory.remove(listOf("dog", "cat"), "CAT"),
        )
    }

    @Test
    fun `encode-decode round trip keeps order and cap`() {
        val entries = listOf("圆框眼镜", "sunset", "children playing", "cat", "dog", "sixth")
        val encoded = SearchHistory.encode(entries)
        assertEquals(entries.take(5), SearchHistory.decode(encoded))
        assertEquals(emptyList<String>(), SearchHistory.decode(null))
        assertEquals(emptyList<String>(), SearchHistory.decode(""))
    }

    @Test
    fun `decode drops blank and duplicate lines`() {
        assertEquals(
            listOf("dog", "cat", "bird"),
            SearchHistory.decode("dog\n\n cat \nDOG\nbird\n"),
        )
    }
}
