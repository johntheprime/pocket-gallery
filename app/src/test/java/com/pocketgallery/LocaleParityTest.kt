package com.pocketgallery

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every UI string must exist in all four locales (values, en, zh-rCN, zh-rTW). */
class LocaleParityTest {

    private fun resDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val direct = File(dir, "src/main/res")
            if (direct.isDirectory) return direct
            val nested = File(dir, "app/src/main/res")
            if (nested.isDirectory) return nested
            dir = dir.parentFile
        }
        error("Cannot locate app/src/main/res from user.dir=${System.getProperty("user.dir")}")
    }

    private fun keys(folder: String): Set<String> {
        val file = File(resDir(), "$folder/strings.xml")
        assertTrue("missing ${file.path}", file.isFile)
        val names = Regex("""<string\s+name="([A-Za-z0-9_]+)"""").findAll(file.readText())
            .map { it.groupValues[1] }
            .toList()
        assertEquals("duplicate keys in $folder", names.size, names.toSet().size)
        return names.toSet()
    }

    @Test
    fun `all four locales share the same string keys`() {
        val base = keys("values")
        val en = keys("values-en")
        val cn = keys("values-zh-rCN")
        val tw = keys("values-zh-rTW")
        assertEquals("values vs values-en", en, base)
        assertEquals("values vs values-zh-rCN", cn, base)
        assertEquals("values vs values-zh-rTW", tw, base)
        assertTrue("unexpectedly few strings: ${base.size}", base.size > 150)
    }
}
