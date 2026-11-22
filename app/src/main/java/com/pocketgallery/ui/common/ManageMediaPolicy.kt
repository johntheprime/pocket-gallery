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

    /**
     * Offer the one-time "modify media" grant for compression. Android needs
     * both MANAGE_MEDIA and ACCESS_MEDIA_LOCATION before a write request is
     * silent; a real `rw` probe also catches OEM builds where MediaProvider
     * still denies the overwrite. Any missing signal means the user will keep
     * seeing the per-photo system confirmation.
     */
    fun shouldOfferOneTimeGrant(
        manageMediaGranted: Boolean,
        locationGranted: Boolean,
        canWrite: Boolean,
    ): Boolean = !manageMediaGranted || !locationGranted || !canWrite

    /** Settings row summary: granted vs. still missing. */
    fun settingsSummaryRes(manageMediaGranted: Boolean): Int =
        if (manageMediaGranted) {
            R.string.settings_manage_media_granted
        } else {
            R.string.settings_manage_media_missing
        }
}
