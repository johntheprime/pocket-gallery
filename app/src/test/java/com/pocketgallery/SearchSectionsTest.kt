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
}
