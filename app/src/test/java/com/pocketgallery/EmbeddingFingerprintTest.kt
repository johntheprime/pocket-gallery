package com.pocketgallery

import com.pocketgallery.data.embedding.EmbeddingFingerprint
import com.pocketgallery.data.embedding.ImagePreprocessor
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
    fun `custom model variant invalidates even with identical asset sizes`() {
        val bundled = EmbeddingFingerprint.compute(10, 20, 30)
        val custom = EmbeddingFingerprint.compute(10, 20, 30, variant = "mobileclip-custom-abc")
        assertEquals(bundled, EmbeddingFingerprint.compute(10, 20, 30, variant = ""))
        assertNotEquals(bundled, custom)
        assertNotEquals(custom, EmbeddingFingerprint.compute(10, 20, 30, variant = "mobileclip-custom-def"))
    }

    @Test
    fun `fingerprint input contract matches bundled preprocessing`() {
        assertEquals(136, ImagePreprocessor.INPUT_SIZE)
        assertEquals(ImagePreprocessor.INPUT_SIZE, EmbeddingFingerprint.INPUT_SIZE)
    }

    @Test
    fun `custom model input size participates in fingerprint`() {
        val bundled = EmbeddingFingerprint.compute(10, 20, 30)
        val legacy = EmbeddingFingerprint.compute(10, 20, 30, inputSize = 256)
        assertEquals(EmbeddingFingerprint.compute(10, 20, 30, inputSize = 136), bundled)
        assertNotEquals(bundled, legacy)
        assertEquals(legacy, EmbeddingFingerprint.compute(10, 20, 30, inputSize = 256))
    }

    @Test
    fun `index label keeps the model version readable`() {
        assertEquals("mobileclip-s0-136-v7", EmbeddingFingerprint.indexLabel("mobileclip-s0-136-v7", ""))
        assertEquals(
            "mobileclip-s0-136-v7+0123456789abcdef",
            EmbeddingFingerprint.indexLabel("mobileclip-s0-136-v7", "0123456789abcdef"),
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
