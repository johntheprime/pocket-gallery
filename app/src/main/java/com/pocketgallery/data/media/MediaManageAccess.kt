package com.pocketgallery.data.media

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings

/**
 * MANAGE_MEDIA special app access (Android 12+). When granted, MediaStore
 * trash/write requests apply without the per-item system confirmation.
 * The system page has no result callback: re-check [isGranted] on resume.
 */
object MediaManageAccess {

    fun isGranted(context: Context): Boolean = MediaStore.canManageMedia(context)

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
