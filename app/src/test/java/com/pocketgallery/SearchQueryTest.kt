package com.pocketgallery

import com.pocketgallery.data.search.SearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchQueryTest {

    @Test
    fun `blank input has no match string`() {
        assertNull(SearchQuery.match(""))
        assertNull(SearchQuery.match("   "))
    }

    @Test
    fun `ascii queries are lowercased`() {
        assertEquals("img", SearchQuery.match("IMG"))
        assertEquals("img 2022", SearchQuery.match("IMG_2022"))
    }

    @Test
    fun `cjk queries use overlapping bigrams`() {
        assertEquals("中国 国银 银行", SearchQuery.match("中国银行"))
        // One character still matches via a unigram.
        assertEquals("猫", SearchQuery.match("猫"))
    }
}
