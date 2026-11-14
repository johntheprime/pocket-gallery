package com.pocketgallery

import com.pocketgallery.data.text.BigramTokenizer
import org.junit.Assert.assertEquals
import org.junit.Test

class BigramTokenizerTest {

    @Test
    fun `cjk run becomes overlapping bigrams`() {
        assertEquals(
            listOf("中文", "文搜", "搜索"),
            BigramTokenizer.tokens("中文搜索"),
        )
    }

    @Test
    fun `single cjk char is kept as unigram`() {
        assertEquals(listOf("照"), BigramTokenizer.tokens("照"))
    }

    @Test
    fun `ascii words stay whole and lowercase`() {
        assertEquals(
            listOf("img", "20221001", "jpg"),
            BigramTokenizer.tokens("IMG_20221001.jpg"),
        )
    }

    @Test
    fun `mixed cjk and ascii`() {
        assertEquals(
            listOf("图片", "2", "test"),
            BigramTokenizer.tokens("图片2 Test"),
        )
    }

    @Test
    fun `punctuation and whitespace separate tokens`() {
        assertEquals(
            listOf("2022", "10", "01", "水印", "文字"),
            BigramTokenizer.tokens("2022/10/01 水印·文字"),
        )
    }

    @Test
    fun `blank input yields empty list`() {
        assertEquals(emptyList<String>(), BigramTokenizer.tokens("   "))
        assertEquals(emptyList<String>(), BigramTokenizer.tokens(""))
    }

    @Test
    fun `segmentForIndex produces space joined tokens`() {
        assertEquals("中文 文搜 搜索", BigramTokenizer.segmentForIndex("中文搜索"))
    }

    @Test
    fun `query and index segmentation agree`() {
        val index = BigramTokenizer.segmentForIndex("截图工具教程")
        assertEquals(index, BigramTokenizer.segmentForQuery("截图工具教程"))
    }
}
