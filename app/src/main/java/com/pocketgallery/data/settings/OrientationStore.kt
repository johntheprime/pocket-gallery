package com.pocketgallery.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Synchronous orientation preference. MainActivity reads it before the first
 * frame in onCreate() so the lock applies from launch without a reorientation
 * flash (DataStore would resolve asynchronously); the StateFlow mirrors every
 * change so the running activity applies new choices immediately.
 * SharedPreferences mirrors the LanguageStore pattern.
 */
class OrientationStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val state = MutableStateFlow(read())

    val flow: StateFlow<AppOrientation> get() = state

    /** Current choice, read synchronously from disk. */
    val current: AppOrientation get() = read()

    fun set(orientation: AppOrientation) {
        prefs.edit().putString(KEY, orientation.key).apply()
        state.value = orientation
    }

    private fun read(): AppOrientation = AppOrientation.fromKey(prefs.getString(KEY, null))

    private companion object {
        const val PREFS = "pocketgallery_orientation"
        const val KEY = "orientation"
    }
}
