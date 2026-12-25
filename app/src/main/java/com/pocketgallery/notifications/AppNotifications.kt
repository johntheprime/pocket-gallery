package com.pocketgallery.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Runtime notification permission + notification settings helpers. Android 13
 * requires POST_NOTIFICATIONS before any worker notification becomes visible;
 * pre-13 the user can still disable app notifications in system settings.
 */
object AppNotifications {

    private const val PREFS = "permissions"
    private const val KEY_NOTIFICATION_ASKED = "notification_permission_asked"

    /** Whether POST_NOTIFICATIONS (or the legacy app notification toggle) is granted. */
    fun hasPermission(context: Context): Boolean {
        val app = context.applicationContext
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(app).areNotificationsEnabled()
        }
    }

    /** Whether notifications will actually reach the notification drawer. */
    fun areEnabled(context: Context): Boolean {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasPermission(app)
        ) {
            return false
        }
        return NotificationManagerCompat.from(app).areNotificationsEnabled()
    }

    /** Ask the runtime permission at most once automatically per install. */
    fun permissionAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATION_ASKED, false)

    fun markPermissionAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_NOTIFICATION_ASKED, true).apply()
    }

    /** Open this app's notification settings so the user can turn alerts back on. */
    fun openSettings(context: Context) {
        val app = context.applicationContext
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
                putExtra(NotificationManager.EXTRA_NOTIFICATION_CHANNEL_ID, "object-index")
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${app.packageName}"),
            )
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
