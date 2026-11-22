package com.pocketgallery.data.media

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * MANAGE_MEDIA special app access (Android 12+). When granted, MediaStore
 * trash/write requests apply without the per-item system confirmation.
 * The system page has no result callback: re-check [isGranted] on resume.
 */
object MediaManageAccess {

    fun isGranted(context: Context): Boolean = MediaStore.canManageMedia(context)

    /**
     * Android also requires ACCESS_MEDIA_LOCATION before write requests are
     * silent; otherwise MANAGE_MEDIA alone still pops the per-photo consent.
     */
    fun hasLocationAccess(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun requestIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA)
            .setData(Uri.parse("package:${context.packageName}"))

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${context.packageName}"))

    /** Opens the media-management page; falls back to this app's settings. */
    fun openSettings(context: Context) {
        try {
            context.startActivity(requestIntent(context))
        } catch (e: ActivityNotFoundException) {
            context.startActivity(appDetailsIntent(context))
        }
    }
}
