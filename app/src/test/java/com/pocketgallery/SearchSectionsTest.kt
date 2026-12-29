package com.pocketgallery

import com.pocketgallery.data.search.SearchSections
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchSectionsTest {

    @Test
    fun `semantic order is preserved`() {
        assertEquals(
            listOf(9L, 4L, 7L),
            SearchSections.relatedIds(exactIds = emptySet(), semanticIds = listOf(9L, 4L, 7L)),
        )
    }

    @Test
    fun `exact matches are never repeated in the related section`() {
        assertEquals(
            listOf(9L, 7L),
            SearchSections.relatedIds(exactIds = setOf(4L), semanticIds = listOf(9L, 4L, 7L)),
        )
    }

    @Test
    fun `duplicate semantic ids are dropped once`() {
        assertEquals(
            listOf(9L, 4L),
            SearchSections.relatedIds(exactIds = emptySet(), semanticIds = listOf(9L, 4L, 9L, 4L)),
        )
    }

    @Test
    fun `every semantic hit matching the text leaves no related section`() {
        assertEquals(
            emptyList<Long>(),
            SearchSections.relatedIds(exactIds = setOf(1L, 2L), semanticIds = listOf(1L, 2L)),
        )
    }

    @Test
    fun `no semantic hits means no related section`() {
        assertEquals(
            emptyList<Long>(),
            SearchSections.relatedIds(exactIds = setOf(1L), semanticIds = emptyList()),
        )
    }

    @Test
    fun `common ids keep only photos matching every condition`() {
        assertEquals(
            setOf(2L, 3L),
            SearchSections.commonIds(listOf(setOf(1L, 2L, 3L), setOf(2L, 3L, 4L), setOf(3L, 2L))),
        )
        assertEquals(emptySet<Long>(), SearchSections.commonIds(emptyList()))
        assertEquals(emptySet<Long>(), SearchSections.commonIds(listOf(setOf(1L), setOf(2L))))
    }

    @Test
    fun `combine confidence requires every condition and averages scores`() {
        val ranked = SearchSections.combineConfidence(
            listOf(
                mapOf(1L to 0.6f, 2L to 0.8f, 3L to 0.8f),
                mapOf(1L to 0.8f, 2L to 0.8f, 3L to 0.8f, 4L to 0.99f),
            ),
        )
        // 4 is only in the second condition; 2/3 tie at 0.8 and sort by id.
        assertEquals(listOf(2L, 3L, 1L), ranked.map { it.first })
        assertEquals(0.8f, ranked[0].second, 1e-6f)
        assertEquals(0.7f, ranked[2].second, 1e-6f)
        assertEquals(
            listOf(5L to 0.9f, 2L to 0.4f),
            SearchSections.combineConfidence(listOf(mapOf(2L to 0.4f, 5L to 0.9f))),
        )
        assertEquals(emptyList<Pair<Long, Float>>(), SearchSections.combineConfidence(emptyList()))
    }
}
