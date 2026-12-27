package com.pocketgallery

import com.pocketgallery.ui.common.ManageMediaPolicy
import com.pocketgallery.ui.common.WriteAccessPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManageMediaPolicyTest {

    @Test
    fun `one-time grant is offered when any write signal is missing`() {
        assertTrue(
            ManageMediaPolicy.shouldOfferOneTimeGrant(
                manageMediaGranted = false,
                locationGranted = true,
                canWrite = true,
            ),
        )
        assertTrue(
            ManageMediaPolicy.shouldOfferOneTimeGrant(
                manageMediaGranted = true,
                locationGranted = false,
                canWrite = true,
            ),
        )
        assertTrue(
            ManageMediaPolicy.shouldOfferOneTimeGrant(
                manageMediaGranted = true,
                locationGranted = true,
                canWrite = false,
            ),
        )
        assertFalse(
            ManageMediaPolicy.shouldOfferOneTimeGrant(
                manageMediaGranted = true,
                locationGranted = true,
                canWrite = true,
            ),
        )
    }

    @Test
    fun `batch write access prefers direct writes, then one all-files trip, then explicit chunk choice`() {
        // A passing rw probe always wins — no system UI at all.
        assertEquals(
            WriteAccessPlan.DIRECT,
            ManageMediaPolicy.planWriteAccess(sampleWritable = true, allFilesPrompted = false),
        )
        assertEquals(
            WriteAccessPlan.DIRECT,
            ManageMediaPolicy.planWriteAccess(sampleWritable = true, allFilesPrompted = true),
        )
        // First failure offers the one-time All-files-access settings trip instead
        // of N sequential chunk dialogs.
        assertEquals(
            WriteAccessPlan.GRANT_ALL_FILES,
            ManageMediaPolicy.planWriteAccess(sampleWritable = false, allFilesPrompted = false),
        )
        // After the trip still not writable → OFFER chunks explicitly (never
        // auto-launch N chunk dialogs without the user's explicit choice).
        assertEquals(
            WriteAccessPlan.OFFER_CHUNKED_CONSENT,
            ManageMediaPolicy.planWriteAccess(sampleWritable = false, allFilesPrompted = true),
        )
    }

    @Test
    fun `settings summary reflects the grant state`() {
        assertEquals(
            R.string.settings_manage_media_missing,
            ManageMediaPolicy.settingsSummaryRes(manageMediaGranted = false),
        )
        assertEquals(
            R.string.settings_manage_media_granted,
            ManageMediaPolicy.settingsSummaryRes(manageMediaGranted = true),
        )
        assertNotEquals(
            ManageMediaPolicy.settingsSummaryRes(manageMediaGranted = false),
            ManageMediaPolicy.settingsSummaryRes(manageMediaGranted = true),
        )
    }
}
