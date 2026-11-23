package com.pocketgallery

import com.pocketgallery.data.compress.exifDateLocal
import com.pocketgallery.data.compress.mediaDatesRestored
import com.pocketgallery.data.compress.preservedDateTakenMs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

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

    @Test
    fun `scan verification only accepts when the provider kept the capture date`() {
        assertTrue(
            mediaDatesRestored(
                requestedTakenMs = 1_700_000_000_000,
                currentTakenMs = 1_700_000_000_000,
                requestedAddedSec = 1_600_000_000,
                currentAddedSec = 1_600_000_000,
            ),
        )
        // A scan that leaves the write time behind must be reported as a miss.
        assertFalse(
            mediaDatesRestored(
                requestedTakenMs = 1_700_000_000_000,
                currentTakenMs = 1_900_000_000_000,
                requestedAddedSec = 1_600_000_000,
                currentAddedSec = 1_600_000_000,
            ),
        )
        assertFalse(
            mediaDatesRestored(
                requestedTakenMs = 1_700_000_000_000,
                currentTakenMs = 1_700_000_000_000,
                requestedAddedSec = 1_600_000_000,
                currentAddedSec = 1_900_000_000,
            ),
        )
        // DATE_ADDED is optional; a null request only checks DATE_TAKEN.
        assertTrue(
            mediaDatesRestored(
                requestedTakenMs = 1_700_000_000_000,
                currentTakenMs = 1_700_000_000_000,
                requestedAddedSec = null,
                currentAddedSec = 1_900_000_000,
            ),
        )
    }

    @Test
    fun `scan verification tolerates sub-second truncation`() {
        // EXIF has second precision: the scanner rounds the stamp down.
        assertTrue(
            mediaDatesRestored(
                requestedTakenMs = 1_700_000_000_987,
                currentTakenMs = 1_700_000_000_000,
                requestedAddedSec = null,
                currentAddedSec = null,
            ),
        )
    }

    @Test
    fun `EXIF capture dates are stamped in device-local time with an offset`() {
        // 2023-11-14T22:13:20Z is 2023-11-15 06:13:20 in Shanghai. Local time
        // plus the matching offset survives scanners that ignore the offset.
        val shanghai = TimeZone.getTimeZone("Asia/Shanghai")
        val stamp = exifDateLocal(1_700_000_000_000, shanghai)
        assertEquals("2023:11:15 06:13:20", stamp.dateTime)
        assertEquals("+08:00", stamp.offset)
    }

    @Test
    fun `EXIF offset follows daylight saving and negative zones`() {
        val newYork = TimeZone.getTimeZone("America/New_York")
        // 2023-11-14 is EST (UTC-5).
        val stamp = exifDateLocal(1_700_000_000_000, newYork)
        assertEquals("2023:11:14 17:13:20", stamp.dateTime)
        assertEquals("-05:00", stamp.offset)
    }
}
