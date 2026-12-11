package com.pocketgallery

import com.pocketgallery.data.embedding.EmbeddingFingerprint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddingFingerprintTest {

    @Test
    fun `fingerprint is stable and short`() {
        val a = EmbeddingFingerprint.compute(45_543_630, 42_799_238, 2_224_081)
        val b = EmbeddingFingerprint.compute(45_543_630, 42_799_238, 2_224_081)
        assertEquals(a, b)
        assertEquals(16, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
    }

    @Test
    fun `fingerprint changes with any model asset`() {
        val base = EmbeddingFingerprint.compute(1, 2, 3)
        assertNotEquals(base, EmbeddingFingerprint.compute(1, 2, 4))
        assertNotEquals(base, EmbeddingFingerprint.compute(1, 9, 3))
        assertNotEquals(base, EmbeddingFingerprint.compute(9, 2, 3))
    }

    @Test
    fun `index label keeps the model version readable`() {
        assertEquals("mobileclip-s0-256-v6", EmbeddingFingerprint.indexLabel("mobileclip-s0-256-v6", ""))
        assertEquals(
            "mobileclip-s0-256-v6+0123456789abcdef",
            EmbeddingFingerprint.indexLabel("mobileclip-s0-256-v6", "0123456789abcdef"),
        )
    }

    @Test
    fun `missing stored fingerprint adopts without invalidating`() {
        assertFalse(EmbeddingFingerprint.invalidatesIndex(null, "v6+abc"))
    }

    @Test
    fun `matching recipe keeps the index`() {
        assertFalse(EmbeddingFingerprint.invalidatesIndex("v6+abc", "v6+abc"))
    }

    @Test
    fun `changed recipe or model version invalidates`() {
        assertTrue(EmbeddingFingerprint.invalidatesIndex("v6+abc", "v6+def"))
        assertTrue(EmbeddingFingerprint.invalidatesIndex("v6+abc", "v7+abc"))
    }

    @Test
    fun `blank current fingerprint never wipes the index`() {
        assertFalse(EmbeddingFingerprint.invalidatesIndex("v6+abc", ""))
    }
}
