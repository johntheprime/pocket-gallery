package com.pocketgallery

import com.pocketgallery.ui.common.OneShotMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OneShotMessageTest {

    @Test
    fun `banner is posted with a fresh id`() {
        val msg = OneShotMessage<String>()
        msg.post("a")
        assertEquals("a", msg.value?.value)
        msg.post("b")
        assertEquals("b", msg.value?.value)
        assertEquals(2, msg.value?.id)
    }

    @Test
    fun `consume clears and never replays`() {
        val msg = OneShotMessage<Int>()
        msg.post(7)
        msg.consume()
        assertNull(msg.value)
        // Double-consume and re-entry stay clean.
        msg.consume()
        assertNull(msg.value)
    }
}
