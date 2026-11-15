package com.pocketgallery.ui.common

import com.pocketgallery.R

/**
 * MANAGE_MEDIA UX policy: without the special access, MediaStore asks for
 * confirmation on every trash/write request. Keep the prompt logic pure so
 * the mapping can be unit-tested without an Android context.
 */
object ManageMediaPolicy {

    /** Offer the system-settings shortcut before the OS confirmation dialog. */
    fun shouldPromptBeforeDelete(manageMediaGranted: Boolean): Boolean = !manageMediaGranted

    /** Settings row summary: granted vs. still missing. */
    fun settingsSummaryRes(manageMediaGranted: Boolean): Int =
        if (manageMediaGranted) {
            R.string.settings_manage_media_granted
        } else {
            R.string.settings_manage_media_missing
        }
}
