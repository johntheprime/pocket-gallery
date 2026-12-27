package com.pocketgallery.ui.common

import com.pocketgallery.R

/** Batch write-access routing decision; see [ManageMediaPolicy.planWriteAccess]. */
enum class WriteAccessPlan { DIRECT, GRANT_ALL_FILES, OFFER_CHUNKED_CONSENT }

/**
 * Batch write-access UX policy for compression / restore.
 *
 * Pure mapping kept independent of Android context so it can be unit-tested.
 */
object ManageMediaPolicy {
    /**
     * Offer the one-time "modify media" grant for compression. Android needs
     * both MANAGE_MEDIA and ACCESS_MEDIA_LOCATION before a write request is
     * silent; a real `rw` probe also catches devices where direct overwrite is
     * still denied.
     */
    fun shouldOfferOneTimeGrant(
        manageMediaGranted: Boolean,
        locationGranted: Boolean,
        canWrite: Boolean,
    ): Boolean = !manageMediaGranted || !locationGranted || !canWrite

    /**
     * How a batch write (compress / restore) gets write access.
     *
     * The real `rw` probe is the source of truth — MANAGE_MEDIA alone only
     * silences `createWriteRequest`'s dialog on AOSP and still rejects direct
     * non-owned overwrites.
     * - [WriteAccessPlan.DIRECT]: probe passed, write without any system UI.
     * - [WriteAccessPlan.GRANT_ALL_FILES]: probe failed and the user was not
     *   sent to All-files-access settings yet — one settings trip enables
     *   direct MediaStore writes for every future batch (no per-chunk system
     *   activities at all).
     * - [WriteAccessPlan.OFFER_CHUNKED_CONSENT]: settings trip already happened
     *   and writes are still rejected — ask the user explicitly whether to use
     *   chunked `createWriteRequest` consent. Never start chunks automatically.
     */
    fun planWriteAccess(sampleWritable: Boolean, allFilesPrompted: Boolean): WriteAccessPlan = when {
        sampleWritable -> WriteAccessPlan.DIRECT
        !allFilesPrompted -> WriteAccessPlan.GRANT_ALL_FILES
        else -> WriteAccessPlan.OFFER_CHUNKED_CONSENT
    }

    /** Settings row summary: granted vs. still missing. */
    fun settingsSummaryRes(manageMediaGranted: Boolean): Int =
        if (manageMediaGranted) {
            R.string.settings_manage_media_granted
        } else {
            R.string.settings_manage_media_missing
        }
}
