package com.pocketgallery

import com.pocketgallery.data.embedding.EmbeddingConcurrency
import org.junit.Assert.assertEquals
import org.junit.Test

class EmbeddingConcurrencyTest {

    @Test
    fun `phone with eight cores and plenty of ram gets one extra worker`() {
        assertEquals(8, EmbeddingConcurrency.scanWorkers(cores = 7, lowRam = false, totalRamMb = 11_000))
        assertEquals(8, EmbeddingConcurrency.scanWorkers(cores = 8, lowRam = false, totalRamMb = 12_000))
    }

    @Test
    fun `ram tiers cap the shared-session pool`() {
        assertEquals(4, EmbeddingConcurrency.scanWorkers(cores = 8, lowRam = false, totalRamMb = 3_900))
        assertEquals(6, EmbeddingConcurrency.scanWorkers(cores = 8, lowRam = false, totalRamMb = 5_800))
        assertEquals(2, EmbeddingConcurrency.scanWorkers(cores = 8, lowRam = false, totalRamMb = 2_900))
    }

    @Test
    fun `low ram or unknown memory stays conservative`() {
        assertEquals(2, EmbeddingConcurrency.scanWorkers(cores = 8, lowRam = true, totalRamMb = 12_000))
        // Unknown total (null ActivityManager / test host) must not look like "plenty".
        assertEquals(8, EmbeddingConcurrency.scanWorkers(cores = 7, lowRam = false, totalRamMb = 0))
    }

    @Test
    fun `single core stays serial while extra cores add one overlapping worker`() {
        assertEquals(1, EmbeddingConcurrency.scanWorkers(cores = 1, lowRam = false, totalRamMb = 8_000))
        assertEquals(3, EmbeddingConcurrency.scanWorkers(cores = 2, lowRam = false, totalRamMb = 8_000))
    }
}
