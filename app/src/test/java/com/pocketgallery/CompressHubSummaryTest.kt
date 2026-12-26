package com.pocketgallery

import com.pocketgallery.data.compress.CompressHubSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompressHubSummaryTest {

    private val summary = CompressHubSummary(
        targetKb = 100,
        minChars = 100,
        candidateCount = 42,
        matchedCount = 17,
        matchedBytes = 12_345_678L,
        calculatedAtMs = 1_765_000_000_000L,
    )

    @Test
    fun `encode and decode round-trip the cached summary`() {
        assertEquals(summary, CompressHubSummary.decode(summary.encode()))
    }

    @Test
    fun `decode rejects missing, corrupt or inconsistent payloads`() {
        assertNull(CompressHubSummary.decode(null))
        assertNull(CompressHubSummary.decode(""))
        assertNull(CompressHubSummary.decode("2|100|100|42|17|12345678|1"))
        assertNull(CompressHubSummary.decode("1|100|100|42|17|not-a-number|1"))
        assertNull(CompressHubSummary.decode("1|10|100|42|17|500|1"))
        assertNull(CompressHubSummary.decode("1|100|100|4|17|500|1"))
        assertNull(CompressHubSummary.decode("1|100|100|42|17|-1|1"))
    }

    @Test
    fun `cached figures only match the current config`() {
        assertTrue(summary.matchesConfig(targetKb = 100, minChars = 100))
        assertFalse(summary.matchesConfig(targetKb = 120, minChars = 100))
        assertFalse(summary.matchesConfig(targetKb = 100, minChars = 50))
    }
}
