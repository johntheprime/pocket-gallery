package com.pocketgallery

import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VectorMathTest {

    @Test
    fun `dot product of orthogonal vectors is zero`() {
        assertEquals(0f, VectorMath.dot(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-6f)
    }

    @Test
    fun `dot product of identical unit vectors is one`() {
        val v = floatArrayOf(0.6f, 0.8f)
        assertEquals(1f, VectorMath.dot(v, v), 1e-6f)
    }

    @Test
    fun `normalize produces unit length`() {
        val n = VectorMath.normalize(floatArrayOf(3f, 4f))
        assertEquals(1f, VectorMath.l2Norm(n), 1e-6f)
        assertEquals(0.6f, n[0], 1e-6f)
        assertEquals(0.8f, n[1], 1e-6f)
    }

    @Test
    fun `normalize zero vector stays zero`() {
        val n = VectorMath.normalize(floatArrayOf(0f, 0f, 0f))
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), n, 0f)
    }

    @Test
    fun `cosine of identical vectors is one`() {
        val v = floatArrayOf(1f, 2f, 3f)
        assertEquals(1f, VectorMath.cosine(v, v), 1e-6f)
    }

    @Test
    fun `cosine of opposite vectors is minus one`() {
        assertEquals(-1f, VectorMath.cosine(floatArrayOf(1f, 0f), floatArrayOf(-1f, 0f)), 1e-6f)
    }

    @Test
    fun `cosine of orthogonal vectors is zero`() {
        assertEquals(0f, VectorMath.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 5f)), 1e-6f)
    }

    @Test
    fun `cosine with zero vector is zero`() {
        assertEquals(0f, VectorMath.cosine(floatArrayOf(0f, 0f), floatArrayOf(1f, 2f)), 0f)
    }

    @Test
    fun `topK returns highest scoring ids in order`() {
        val query = VectorMath.normalize(floatArrayOf(1f, 0f))
        val ids = longArrayOf(10L, 20L, 30L, 40L)
        val vectors = arrayOf(
            VectorMath.normalize(floatArrayOf(0.1f, 1f)),   // low
            VectorMath.normalize(floatArrayOf(1f, 0.1f)),   // best
            VectorMath.normalize(floatArrayOf(0.7f, 0.7f)), // middle
            VectorMath.normalize(floatArrayOf(-1f, 0f)),    // negative
        )
        val top = VectorMath.topK(query, ids, vectors, k = 2)
        assertEquals(listOf(20L, 30L), top.map { it.id })
        assertTrue(top[0].score > top[1].score)
    }

    @Test
    fun `topK respects minScore and k larger than input`() {
        val query = floatArrayOf(1f, 0f)
        val ids = longArrayOf(1L, 2L)
        val vectors = arrayOf(floatArrayOf(0.9f, 0f), floatArrayOf(0.1f, 0f))
        val top = VectorMath.topK(query, ids, vectors, k = 10, minScore = 0.5f)
        assertEquals(listOf(1L), top.map { it.id })
    }

    @Test
    fun `topK breaks ties by id asc`() {
        val query = floatArrayOf(1f, 0f)
        val ids = longArrayOf(5L, 2L, 9L)
        val vectors = arrayOf(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f), floatArrayOf(1f, 0f))
        val top = VectorMath.topK(query, ids, vectors, k = 2)
        assertEquals(listOf(2L, 5L), top.map { it.id })
    }

    @Test
    fun `topK returns empty for non-positive k`() {
        val top = VectorMath.topK(floatArrayOf(1f), longArrayOf(1L), arrayOf(floatArrayOf(1f)), k = 0)
        assertTrue(top.isEmpty())
    }

    @Test
    fun `topKAll requires every query condition and ranks by mean score`() {
        val queries = listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f))
        val ids = longArrayOf(10L, 20L, 30L, 40L)
        val vectors = arrayOf(
            floatArrayOf(0.8f, 0.6f), // mean 0.7
            floatArrayOf(0.6f, 0.8f), // mean 0.7 (tie with 10 -> id asc)
            floatArrayOf(1f, 0f),     // misses the second condition
            floatArrayOf(0.9f, 0.9f), // mean 0.9 (best)
        )
        val top = VectorMath.topKAll(queries, ids, vectors, k = 10, minScore = 0.5f)
        assertEquals(listOf(40L, 10L, 20L), top.map { it.id })
        assertEquals(0.9f, top[0].score, 1e-6f)
        assertEquals(0.7f, top[1].score, 1e-6f)
    }

    @Test
    fun `topKAll excludes photos below any condition floor`() {
        val queries = listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f))
        val top = VectorMath.topKAll(
            queries,
            longArrayOf(1L, 2L),
            arrayOf(floatArrayOf(0.9f, 0.1f), floatArrayOf(0.9f, 0.6f)),
            k = 10,
            minScore = 0.5f,
        )
        assertEquals(listOf(2L), top.map { it.id })
    }

    @Test
    fun `topKAll returns empty for no queries or non-positive k`() {
        val ids = longArrayOf(1L)
        val vectors = arrayOf(floatArrayOf(1f))
        assertTrue(VectorMath.topKAll(emptyList(), ids, vectors, k = 5).isEmpty())
        assertTrue(VectorMath.topKAll(listOf(floatArrayOf(1f)), ids, vectors, k = 0).isEmpty())
    }

    @Test
    fun `topKGrouped keeps a photo's best variant score within each group`() {
        // Group: "glasses" + "eyeglasses". Photo 1 matches the specific variant
        // strongly, photo 2 matches the base phrase better.
        val groups = listOf(
            listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)),
        )
        val ids = longArrayOf(1L, 2L, 3L)
        val vectors = arrayOf(
            floatArrayOf(0.2f, 0.9f), // best 0.9 via eyeglasses
            floatArrayOf(0.8f, 0.1f), // best 0.8 via glasses
            floatArrayOf(0.1f, 0.1f), // below floor
        )
        val top = VectorMath.topKGrouped(groups, ids, vectors, k = 10, minScore = 0.5f)
        assertEquals(listOf(1L, 2L), top.map { it.id })
        assertEquals(0.9f, top[0].score, 1e-6f)
        assertEquals(0.8f, top[1].score, 1e-6f)
    }

    @Test
    fun `topKGrouped requires every group and ranks by mean of group bests`() {
        val groups = listOf(
            listOf(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f)),
            listOf(floatArrayOf(0f, 1f)),
        )
        val ids = longArrayOf(10L, 20L, 30L)
        val vectors = arrayOf(
            floatArrayOf(0.8f, 0.6f), // mean 0.7
            floatArrayOf(0.6f, 0.8f), // mean 0.7 (tie, id asc)
            floatArrayOf(1f, 0f),     // misses group 2
        )
        val top = VectorMath.topKGrouped(groups, ids, vectors, k = 10, minScore = 0.5f)
        assertEquals(listOf(10L, 20L), top.map { it.id })
    }

    @Test
    fun `topKGrouped handles empty inputs and non-positive k`() {
        val ids = longArrayOf(1L)
        val vectors = arrayOf(floatArrayOf(1f))
        assertTrue(VectorMath.topKGrouped(emptyList(), ids, vectors, k = 5).isEmpty())
        assertTrue(VectorMath.topKGrouped(listOf(emptyList()), ids, vectors, k = 5).isEmpty())
        assertTrue(VectorMath.topKGrouped(listOf(listOf(floatArrayOf(1f))), ids, vectors, k = 0).isEmpty())
    }

    @Test
    fun `float16 roundtrip preserves representative values`() {
        val values = floatArrayOf(0f, -0f, 1f, -1f, 0.5f, -0.5f, 0.1f, 123.5f, 65504f)
        val decoded = VectorMath.decodeFloat16(VectorMath.encodeFloat16(values))
        for (i in values.indices) {
            val expected = values[i]
            val actual = decoded[i]
            val tol = maxOf(1e-3f, abs(expected) * 1e-3f)
            assertEquals("index $i expected $expected got $actual", expected, actual, tol)
        }
    }

    @Test
    fun `float16 encodes inf nan and small values`() {
        val decoded = VectorMath.decodeFloat16(
            VectorMath.encodeFloat16(floatArrayOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN, 1e-8f)),
        )
        assertEquals(Float.POSITIVE_INFINITY, decoded[0])
        assertEquals(Float.NEGATIVE_INFINITY, decoded[1])
        assertTrue(decoded[2].isNaN())
        assertEquals(0f, decoded[3], 0f) // too small -> zero
    }

    @Test
    fun `float16 roundtrip for normalized vector keeps cosine close`() {
        val v = VectorMath.normalize(FloatArray(512) { (it - 256) / 256f })
        val decoded = VectorMath.decodeFloat16(VectorMath.encodeFloat16(v))
        // Quantization error should be tiny for a unit vector.
        val cosine = VectorMath.cosine(v, decoded)
        assertTrue("cosine=$cosine", cosine > 0.999f)
    }

    @Test
    fun `isSaneEmbedding accepts a healthy clip-like vector`() {
        val v = VectorMath.normalize(FloatArray(512) { ((it * 37) % 101 - 50) / 50f })
        assertTrue(VectorMath.isSaneEmbedding(v))
        assertTrue(VectorMath.isUsableImageEmbedding(v))
    }

    @Test
    fun `isSaneEmbedding rejects a single blown-up component`() {
        // Reproduces the on-device artifact: healthy values plus one huge spike.
        val v = VectorMath.normalize(FloatArray(512) { ((it * 37) % 101 - 50) / 50f })
        v[159] = 48128f
        assertFalse(VectorMath.isSaneEmbedding(v))
        assertFalse(VectorMath.isUsableImageEmbedding(VectorMath.normalize(v)))
    }

    @Test
    fun `isSaneEmbedding rejects one-hot vectors`() {
        val oneHot = FloatArray(512)
        oneHot[159] = 1f
        assertFalse(VectorMath.isSaneEmbedding(oneHot))
    }

    @Test
    fun `isSaneEmbedding rejects zero nan and tiny vectors`() {
        assertFalse(VectorMath.isSaneEmbedding(FloatArray(512)))
        val nan = FloatArray(512) { 0.04f }
        nan[7] = Float.NaN
        assertFalse(VectorMath.isSaneEmbedding(nan))
        assertFalse(VectorMath.isSaneEmbedding(FloatArray(4) { 0.5f }))
    }

    @Test
    fun `isUsableImageEmbedding accepts bright and dark scene magnitudes`() {
        // Measured on device with the bundled vision graph (no output norm):
        // ordinary photos ~0.66-1.15, white UI screenshot 2.5035, all black
        // 3.0124. Rejecting 2.5 made those screenshots permanently "pending",
        // so every app launch restarted indexing.
        val base = VectorMath.normalize(FloatArray(512) { ((it * 37) % 101 - 50) / 50f })
        for (norm in floatArrayOf(0.66f, 1.15f, 2.5035f, 3.0124f)) {
            val scaled = base.copyOf().also { arr -> for (i in arr.indices) arr[i] *= norm }
            assertEquals(norm, VectorMath.l2Norm(scaled), 1e-3f)
            assertTrue("norm=$norm", VectorMath.isUsableImageEmbedding(scaled))
        }
    }

    @Test
    fun `isUsableImageEmbedding rejects double-normalized magnitude`() {
        val v = FloatArray(512) { ((it * 37) % 101 - 50) / 50f }
        val scaled = VectorMath.normalize(v).copyOf().also { arr -> for (i in arr.indices) arr[i] *= 1e6f }
        assertTrue(VectorMath.isSaneEmbedding(scaled)) // scale-free check passes
        assertFalse(VectorMath.isUsableImageEmbedding(scaled))
    }
}
