package com.pocketgallery

import com.pocketgallery.data.settings.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class AppLanguageTest {

    @Test
    fun `known tags map to the bundled languages`() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.fromTag("zh-rCN"))
        assertEquals(AppLanguage.TRADITIONAL_CHINESE, AppLanguage.fromTag("zh-rTW"))
    }

    @Test
    fun `missing or unknown tags follow the system`() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("fr"))
        assertNull(AppLanguage.SYSTEM.locale)
    }

    @Test
    fun `locale values match the resource qualifiers`() {
        assertEquals(Locale.ENGLISH, AppLanguage.ENGLISH.locale)
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.SIMPLIFIED_CHINESE.locale)
        assertEquals(Locale.TRADITIONAL_CHINESE, AppLanguage.TRADITIONAL_CHINESE.locale)
    }
}
