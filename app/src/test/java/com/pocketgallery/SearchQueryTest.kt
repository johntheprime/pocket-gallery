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
        assertTrue(SearchQuery.conditions("  ").isEmpty())
        assertTrue(SearchQuery.matches(" , ; ").isEmpty())
        assertTrue(SearchQuery.semanticTexts("  ").isEmpty())
    }

    @Test
    fun `comma and semicolon split AND conditions`() {
        assertEquals(
            listOf("red", "metallic glasses"),
            SearchQuery.conditions("red, metallic glasses"),
        )
        assertEquals(
            listOf("红色", "金属眼镜", "夜晚"),
            SearchQuery.conditions(" 红色，金属眼镜； 夜晚， "),
        )
        assertEquals(
            listOf("red", "glasses"),
            SearchQuery.conditions("red, RED, glasses; red"),
        )
    }

    @Test
    fun `each condition gets its own FTS match string`() {
        assertEquals(
            listOf("red", "metallic glasses"),
            SearchQuery.matches("red, metallic glasses"),
        )
        // Existing single-condition match output stays unchanged.
        assertEquals("red metallic glasses", SearchQuery.match("red, metallic glasses"))
    }

    @Test
    fun `semantic texts translate every condition or skip the semantic half`() {
        assertEquals(
            listOf("red", "metallic glasses"),
            SearchQuery.semanticTexts("red, metallic glasses"),
        )
        assertEquals(
            listOf("red", "round glasses"),
            SearchQuery.semanticTexts("红色，圆框眼镜"),
        )
        // One untranslatable condition must not silently loosen the AND query.
        assertTrue(SearchQuery.semanticTexts("red, 龙").isEmpty())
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

    @Test
    fun `plural queries also match their singular form`() {
        assertEquals(
            listOf(listOf("glasses", "glass")),
            SearchQuery.matchVariants("glasses"),
        )
        assertEquals(
            listOf(listOf("red"), listOf("metallic glasses", "metallic glass")),
            SearchQuery.matchVariants("red, metallic glasses"),
        )
        assertEquals(
            listOf(listOf("photo")),
            SearchQuery.matchVariants("photo"),
        )
        // CJK tokens are untouched.
        assertEquals(
            listOf(listOf("眼镜")),
            SearchQuery.matchVariants("眼镜"),
        )
    }

    @Test
    fun `singular candidate handles common plural endings`() {
        assertEquals("glass", SearchQuery.singularCandidate("glasses"))
        assertEquals("class", SearchQuery.singularCandidate("classes"))
        assertEquals("box", SearchQuery.singularCandidate("boxes"))
        assertEquals("watch", SearchQuery.singularCandidate("watches"))
        assertEquals("story", SearchQuery.singularCandidate("stories"))
        assertEquals("photo", SearchQuery.singularCandidate("photos"))
        assertNull(SearchQuery.singularCandidate("glass"))
        assertNull(SearchQuery.singularCandidate("status"))
        assertNull(SearchQuery.singularCandidate("analysis"))
        assertNull(SearchQuery.singularCandidate("眼镜"))
    }

    @Test
    fun `semantic groups expand glasses with specific synonyms`() {
        assertEquals(
            listOf(listOf("glasses", "eyeglasses", "spectacles")),
            SearchQuery.semanticGroups("眼镜"),
        )
        assertEquals(
            listOf(listOf("red"), listOf("glasses", "eyeglasses", "spectacles")),
            SearchQuery.semanticGroups("红色，眼镜"),
        )
        assertEquals(
            listOf(listOf("eyeglasses", "glasses", "spectacles")),
            SearchQuery.semanticGroups("eyeglasses"),
        )
        // Untranslatable condition still disables the semantic half.
        assertTrue(SearchQuery.semanticGroups("red, 龙").isEmpty())
        // Generic terms keep a single base phrase.
        assertEquals(listOf(listOf("cat")), SearchQuery.semanticGroups("猫"))
    }
}
