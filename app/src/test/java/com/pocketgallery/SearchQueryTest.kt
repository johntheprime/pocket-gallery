package com.pocketgallery

import com.pocketgallery.data.search.SearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun `unsupported semantic scripts are detected`() {
        // Han, including a supplementary-plane character.
        assertTrue(SearchQuery.hasUnsupportedSemanticScript("蓝色花纹布料"))
        assertTrue(SearchQuery.hasUnsupportedSemanticScript("\uD840\uDC00"))
        // Japanese kana and Hangul.
        assertTrue(SearchQuery.hasUnsupportedSemanticScript("ひらがな"))
        assertTrue(SearchQuery.hasUnsupportedSemanticScript("カタカナ"))
        assertTrue(SearchQuery.hasUnsupportedSemanticScript("한국어"))
        // A mostly-English query with one CJK word still degrades.
        assertTrue(SearchQuery.hasUnsupportedSemanticScript("purple 花纹 fabric"))
    }

    @Test
    fun `latin and emoji queries keep the semantic half`() {
        assertFalse(SearchQuery.hasUnsupportedSemanticScript("purple patterned fabric"))
        assertFalse(SearchQuery.hasUnsupportedSemanticScript("crème brûlée"))
        assertFalse(SearchQuery.hasUnsupportedSemanticScript("📷 screenshot"))
        assertFalse(SearchQuery.hasUnsupportedSemanticScript(""))
    }

    @Test
    fun `semantic text translates recognized chinese and passes latin through`() {
        assertEquals("cat", SearchQuery.semanticText("猫"))
        assertEquals("cat", SearchQuery.semanticText("貓"))
        assertEquals("blue pattern fabric", SearchQuery.semanticText("蓝色花纹布料"))
        assertEquals("purple patterned fabric", SearchQuery.semanticText("purple patterned fabric"))
        assertEquals("purple pattern fabric", SearchQuery.semanticText("purple 花纹 fabric"))
    }

    @Test
    fun `semantic text rejects untranslatable or unsupported scripts`() {
        assertNull(SearchQuery.semanticText("龙"))
        assertNull(SearchQuery.semanticText("ひらがな"))
        assertNull(SearchQuery.semanticText("한국어"))
        assertNull(SearchQuery.semanticText(""))
        assertNull(SearchQuery.semanticText("   "))
    }
}
