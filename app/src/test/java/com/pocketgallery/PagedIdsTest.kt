package com.pocketgallery

import com.pocketgallery.data.db.PagedIds
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PagedIdsTest {

    @Test
    fun `loads every page and stops at the short final page`() = runTest {
        val pages = mapOf(
            0 to (1L..900L).toList(),
            900 to (901L..1800L).toList(),
            1800 to (1801L..1900L).toList(),
        )
        val seen = mutableListOf<Pair<Int, Int>>()
        val ids = PagedIds.load(pageSize = 900) { limit, offset ->
            seen.add(limit to offset)
            pages[offset].orEmpty()
        }

        assertEquals((1L..1900L).toList(), ids)
        assertEquals(listOf(900 to 0, 900 to 900, 900 to 1800), seen)
    }

    @Test
    fun `empty first page stops immediately`() = runTest {
        var calls = 0
        val ids = PagedIds.load { _, _ -> calls++; emptyList() }
        assertEquals(emptyList<Long>(), ids)
        assertEquals(1, calls)
    }
}
