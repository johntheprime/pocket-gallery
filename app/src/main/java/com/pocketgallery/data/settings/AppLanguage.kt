package com.pocketgallery.data.settings

import java.util.Locale

/** Languages bundled in the APK (no runtime downloads — the app is offline). */
enum class AppLanguage(val tag: String, val locale: Locale?) {
    SYSTEM("", null),
    ENGLISH("en", Locale.ENGLISH),
    SIMPLIFIED_CHINESE("zh-rCN", Locale.SIMPLIFIED_CHINESE),
    TRADITIONAL_CHINESE("zh-rTW", Locale.TRADITIONAL_CHINESE),
    ;

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag == tag.orEmpty() } ?: SYSTEM
    }
}
