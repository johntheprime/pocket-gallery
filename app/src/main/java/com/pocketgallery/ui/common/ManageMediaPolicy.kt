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
     * Offer the one-time "modify media" grant for compression. `canManageMedia`
     * can report true on OEM builds while MediaProvider still denies the write,
     * so a real `rw` probe is part of the decision: either signal means the
     * user will keep seeing the per-photo system confirmation.
     */
    fun shouldOfferOneTimeGrant(manageMediaGranted: Boolean, canWrite: Boolean): Boolean =
        !manageMediaGranted || !canWrite

    /** Settings row summary: granted vs. still missing. */
    fun settingsSummaryRes(manageMediaGranted: Boolean): Int =
        if (manageMediaGranted) {
            R.string.settings_manage_media_granted
        } else {
            R.string.settings_manage_media_missing
        }
}
