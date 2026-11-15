package com.pocketgallery

import com.pocketgallery.ui.common.TrashPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrashPolicyTest {

    @Test
    fun `in-app confirmation is off by default`() {
        assertFalse(TrashPolicy.CONFIRM_BY_DEFAULT)
    }

    @Test
    fun `only a successful OS request removes the local row`() {
        assertTrue(TrashPolicy.shouldRemoveLocalRow(true))
        assertFalse(TrashPolicy.shouldRemoveLocalRow(false))
    }
}
