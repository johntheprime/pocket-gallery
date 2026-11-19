package com.pocketgallery

import android.content.Context
import com.pocketgallery.data.settings.LanguageStore

/** Applies the in-app language override to an Activity/Application base context. */
object LocaleManager {

    fun wrap(context: Context): Context {
        val locale = LanguageStore(context).language.locale ?: return context // SYSTEM
        java.util.Locale.setDefault(locale)
        val config = context.resources.configuration
        config.setLocale(locale)
        return context.createConfigurationContext(config)
    }
}
