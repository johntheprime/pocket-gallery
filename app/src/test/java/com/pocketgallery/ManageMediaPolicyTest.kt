package com.pocketgallery

import com.pocketgallery.ui.common.ManageMediaPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManageMediaPolicyTest {

    @Test
    fun `prompt is only shown until media management is granted`() {
        assertTrue(ManageMediaPolicy.shouldPromptBeforeDelete(manageMediaGranted = false))
        assertFalse(ManageMediaPolicy.shouldPromptBeforeDelete(manageMediaGranted = true))
    }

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
