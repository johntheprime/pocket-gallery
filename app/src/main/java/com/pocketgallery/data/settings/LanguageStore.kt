package com.pocketgallery.data.settings

import android.content.Context

/**
 * Synchronous language preference. `attachBaseContext()` runs before the DI
 * container and DataStore are ready, so this uses SharedPreferences.
 * An empty tag means "follow the system locale".
 */
class LanguageStore(context: Context) {

    // The base context passed to attachBaseContext() has no applicationContext
    // yet, so read preferences from the context we are actually given.
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val tag: String get() = prefs.getString(KEY, "") ?: ""

    val language: AppLanguage get() = AppLanguage.fromTag(tag)

    fun set(language: AppLanguage) {
        prefs.edit().putString(KEY, language.tag).apply()
    }

    private companion object {
        const val PREFS = "pocketgallery_language"
        const val KEY = "language_tag"
    }
}
