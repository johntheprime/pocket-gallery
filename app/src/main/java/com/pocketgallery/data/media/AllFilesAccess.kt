package com.pocketgallery.data.media

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings

/**
 * One-time "All files access" (`MANAGE_EXTERNAL_STORAGE`) special app access.
 *
 * On AOSP MediaProvider, MANAGE_MEDIA alone only silences the *dialog* inside
 * `createWriteRequest`; direct `openOutputStream` overwrites of other apps'
 * media rows still fail with `RecoverableSecurityException` unless a per-URI
 * grant exists. `MANAGE_EXTERNAL_STORAGE` is the only standard settings grant
 * that makes direct MediaStore writes succeed for arbitrary batch sizes with
 * no per-chunk `PermissionActivity` hops.
 */
object AllFilesAccess {

    fun isGranted(context: Context): Boolean = Environment.isExternalStorageManager()

    fun requestIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            .setData(Uri.parse("package:${context.packageName}"))

    /** Opens this app's "All files access" page; falls back to the global list or app details. */
    fun openSettings(context: Context) {
        try {
            context.startActivity(requestIntent(context))
        } catch (e: ActivityNotFoundException) {
            try {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (e2: ActivityNotFoundException) {
                context.startActivity(MediaManageAccess.appDetailsIntent(context))
            }
        }
    }
}
