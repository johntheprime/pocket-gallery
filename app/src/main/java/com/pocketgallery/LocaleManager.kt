package com.pocketgallery

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pocketgallery.data.settings.AppLanguage
import com.pocketgallery.data.settings.LanguageStore
import java.util.Locale

/**
 * Applies the in-app language override without recreating the Activity.
 * [language] is Compose snapshot state read at the root; a localized context
 * / configuration is provided to the whole tree when it changes, so strings
 * swap instantly while photos and ViewModels stay in memory.
 */
object LocaleManager {

    /** Current in-app language; initialized in MainActivity before composition. */
    var language: AppLanguage by mutableStateOf(AppLanguage.SYSTEM)
        private set

    fun init(context: Context) {
        language = LanguageStore(context).language
        applyDefault(language)
    }

    /** Persist the selection and notify the Compose tree. */
    fun setLanguage(context: Context, selection: AppLanguage) {
        LanguageStore(context).set(selection)
        language = selection
        applyDefault(selection)
    }

    /** Apply the persisted language to a base context (cold start). */
    fun wrap(context: Context): Context {
        val selection = LanguageStore(context).language
        applyDefault(selection)
        return contextFor(context, selection)
    }

    fun contextFor(context: Context, selection: AppLanguage): Context {
        val locale = selection.locale ?: systemLocale()
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        val localized = context.createConfigurationContext(config)
        return LocalizedContext(context, localized)
    }

    /** Keep Activity-backed dialog/window contexts in sync after an in-app switch. */
    fun applyActivityConfiguration(activity: Activity, selection: AppLanguage) {
        val locale = selection.locale ?: systemLocale()
        val config = Configuration(activity.resources.configuration)
        config.setLocale(locale)
        @Suppress("DEPRECATION")
        activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
    }

    private fun applyDefault(selection: AppLanguage) {
        Locale.setDefault(selection.locale ?: systemLocale())
    }

    private fun systemLocale(): Locale =
        Resources.getSystem().configuration.locales[0]

    /**
     * Keeps [base] as the wrapped context so Activity-owner lookups
     * (ActivityResultRegistryOwner, back dispatcher, our findActivity) still
     * walk to the Activity, while resources/strings come from the localized
     * configuration context.
     */
    private class LocalizedContext(
        base: Context,
        private val localized: Context,
    ) : ContextWrapper(base) {
        override fun getResources(): Resources = localized.resources
        override fun getAssets() = localized.assets
    }
}
