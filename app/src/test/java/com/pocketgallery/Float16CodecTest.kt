package com.pocketgallery

import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Regression tests for the float16 storage codec.
 *
 * The subnormal branch used a wrong shift constant, so every component below
 * 2^-14 (a normal occurrence in CLIP embeddings) was encoded as a huge bogus
 * value (e.g. 0.00001 -> 48128). Stored rows then normalized to a near one-hot
 * vector that matched only other broken rows.
 */
class Float16CodecTest {

    @Test
    fun `subnormal range matches ieee 754 binary16 patterns`() {
        // Expected bit patterns produced by a reference implementation (numpy).
        val cases = listOf(
            5.960464477539063e-08f to 0x0001,
            2.9802322387695312e-08f to 0x0000, // rounds to even -> zero
            1.0398643e-05f to 0x00AE,
            -1.0398643e-05f to 0x80AE,
            1e-05f to 0x00A8,
            6.103515625e-05f to 0x0400, // smallest normal half
            -6.103515625e-05f to 0x8400,
        )
        for ((value, expected) in cases) {
            assertEquals(
                "value=$value",
                expected,
                VectorMath.floatToFloat16Bits(value),
            )
        }
    }

    @Test
    fun `tiny components survive the float16 roundtrip`() {
        // 8e-6 used to decode to ~65k.
        val values = floatArrayOf(8e-6f, -8e-6f, 1e-5f, 3e-5f, 6e-5f, -6.1e-5f)
        val decoded = VectorMath.decodeFloat16(VectorMath.encodeFloat16(values))
        for (i in values.indices) {
            val expected = values[i]
            assertTrue(
                "index $i expected $expected got ${decoded[i]}",
                abs(decoded[i] - expected) <= abs(expected) * 1e-2f + 1e-9f,
            )
        }
    }

    @Test
    fun `random clip-like vectors roundtrip without outliers`() {
        val rnd = java.util.Random(42)
        repeat(200) {
            val raw = FloatArray(512) { (rnd.nextGaussian() * 0.05).toFloat() }
            val vector = VectorMath.normalize(raw)
            val decoded = VectorMath.decodeFloat16(VectorMath.encodeFloat16(vector))
            for (i in vector.indices) {
                assertEquals("index $i", vector[i], decoded[i], 1e-3f)
            }
            assertTrue(VectorMath.isUsableImageEmbedding(decoded))
        }
    }

    @Test
    fun `encoding keeps unit norm for stored embeddings`() {
        val rnd = java.util.Random(7)
        repeat(50) {
            val vector = VectorMath.normalize(FloatArray(512) { rnd.nextGaussian().toFloat() })
            val decoded = VectorMath.decodeFloat16(VectorMath.encodeFloat16(vector))
            val norm = VectorMath.l2Norm(decoded)
            assertTrue("norm=$norm", norm in 0.99f..1.01f)
            assertTrue(VectorMath.cosine(vector, decoded) > 0.999f)
        }
    }
}
