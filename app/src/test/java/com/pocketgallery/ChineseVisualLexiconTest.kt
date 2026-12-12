package com.pocketgallery

import com.pocketgallery.data.search.ChineseVisualLexicon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChineseVisualLexiconTest {

    @Test
    fun `simplified concepts map to english`() {
        assertEquals("cat", ChineseVisualLexicon.translate("猫"))
        assertEquals("screenshot", ChineseVisualLexicon.translate("截图"))
        assertEquals("purple", ChineseVisualLexicon.translate("紫色"))
    }

    @Test
    fun `traditional concepts map to the same english`() {
        assertEquals("cat", ChineseVisualLexicon.translate("貓"))
        assertEquals("screenshot", ChineseVisualLexicon.translate("截圖"))
        assertEquals("building", ChineseVisualLexicon.translate("建築"))
        assertEquals("noodles", ChineseVisualLexicon.translate("麵"))
    }

    @Test
    fun `longest alias wins`() {
        // 眼镜 would otherwise win over 圆框眼镜.
        assertEquals("round glasses", ChineseVisualLexicon.translate("圆框眼镜"))
        assertEquals("round glasses", ChineseVisualLexicon.translate("圓框眼鏡"))
        // 花 alone is flower, 花纹 is pattern.
        assertEquals("pattern", ChineseVisualLexicon.translate("花纹"))
        assertEquals("flower", ChineseVisualLexicon.translate("花"))
    }

    @Test
    fun `multi-concept phrases become one english prompt`() {
        assertEquals(
            "blue pattern fabric",
            ChineseVisualLexicon.translate("蓝色花纹布料"),
        )
        assertEquals(
            "children playing",
            ChineseVisualLexicon.translate("孩子们在玩耍"),
        )
        assertEquals(
            "stock market screenshot",
            ChineseVisualLexicon.translate("股票行情截图"),
        )
        assertEquals(
            "a tube",
            ChineseVisualLexicon.translate("一根管子"),
        )
    }

    @Test
    fun `latin words and digits survive a mixed query`() {
        assertEquals(
            "purple pattern fabric",
            ChineseVisualLexicon.translate("purple 花纹 fabric"),
        )
        assertEquals(
            "cat 2024",
            ChineseVisualLexicon.translate("猫 2024"),
        )
    }

    @Test
    fun `unknown chinese has no semantic prompt`() {
        assertNull(ChineseVisualLexicon.translate("龙"))
        assertNull(ChineseVisualLexicon.translate("未知词汇"))
        assertNull(ChineseVisualLexicon.translate(""))
        assertNull(ChineseVisualLexicon.translate("   "))
        assertNull(ChineseVisualLexicon.translate("！？。"))
    }
}
