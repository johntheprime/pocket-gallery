package com.pocketgallery.data.settings

import android.content.pm.ActivityInfo

/**
 * User-chosen screen orientation for the whole app.
 * SYSTEM follows the device rotation (Android default); PORTRAIT and
 * LANDSCAPE lock the activity via [requestedOrientation]. LANDSCAPE uses
 * SENSOR_LANDSCAPE so both landscape directions still follow rotation.
 */
enum class AppOrientation(val key: String) {
    SYSTEM("system"),
    PORTRAIT("portrait"),
    LANDSCAPE("landscape"),
    ;

    /** ActivityInfo constant to assign to Activity.requestedOrientation. */
    val requestedOrientationValue: Int
        get() = when (this) {
            SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }

    companion object {
        val DEFAULT = SYSTEM

        /** Unknown/legacy stored keys fall back to SYSTEM. */
        fun fromKey(key: String?): AppOrientation =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}
