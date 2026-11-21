package com.pocketgallery

import com.pocketgallery.data.compress.preservedDateTakenMs
import org.junit.Assert.assertEquals
import org.junit.Test

/** MediaStore's DATE_TAKEN must stay on the original capture date after a rewrite. */
class PreservedDateTakenTest {

    @Test
    fun `first capture date baseline wins over the rewritten MediaStore value`() {
        assertEquals(
            1_700_000_000_000L,
            preservedDateTakenMs(
                baselineMs = 1_700_000_000_000,
                storedMs = 1_900_000_000_000,
                fallbackMs = 1_800_000_000_000,
            ),
        )
    }

    @Test
    fun `already compressed photos use the value still in MediaStore`() {
        assertEquals(
            1_900_000_000_000L,
            preservedDateTakenMs(baselineMs = null, storedMs = 1_900_000_000_000, fallbackMs = 1_800_000_000_000),
        )
    }

    @Test
    fun `Room value is the last fallback`() {
        assertEquals(
            1_800_000_000_000L,
            preservedDateTakenMs(baselineMs = null, storedMs = null, fallbackMs = 1_800_000_000_000),
        )
    }
}
