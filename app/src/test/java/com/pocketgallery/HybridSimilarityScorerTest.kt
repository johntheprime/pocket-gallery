package com.pocketgallery

import com.pocketgallery.data.embedding.EmbeddingFingerprint
import com.pocketgallery.data.embedding.HybridSimilarityScorer
import com.pocketgallery.data.embedding.ShapeDescriptor
import com.pocketgallery.data.embedding.SimilarityBands
import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridSimilarityScorerTest {

    @Test
    fun `missing shape feature falls back cleanly to CLIP score`() {
        val score = HybridSimilarityScorer.score(
            clipScore = 0.82f,
            shapeScore = null,
            sourceForeground = 0.9f,
            candidateForeground = 0.9f,
        )
        assertEquals(0.82f, score, 1e-6f)
    }

    @Test
    fun `low foreground confidence (screenshots and full-bleed scenes) preserves pure CLIP score`() {
        val score = HybridSimilarityScorer.score(
            clipScore = 0.92f,
            shapeScore = 0.25f,
            sourceForeground = 0.15f,
            candidateForeground = 0.20f,
        )
        assertEquals(0.92f, score, 1e-6f)
    }

    @Test
    fun `low CLIP score is never promoted by accidental shape match`() {
        val score = HybridSimilarityScorer.score(
            clipScore = 0.42f,
            shapeScore = 0.99f,
            sourceForeground = 0.95f,
            candidateForeground = 0.95f,
        )
        assertEquals(0.42f, score, 1e-6f)
    }

    @Test
    fun `localized object reranking promotes same-frame different-texture above different-frame same-texture`() {
        // CLIP alone favors different-frame same-texture (0.81 vs 0.78); shape corrects the order.
        val sameFrameDiffTex = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = 0.89f,
            sourceForeground = 0.90f,
            candidateForeground = 0.88f,
        )
        val diffFrameSameTex = HybridSimilarityScorer.score(
            clipScore = 0.81f,
            shapeScore = 0.66f,
            sourceForeground = 0.90f,
            candidateForeground = 0.91f,
        )
        assertTrue(
            "expected sameFrameDiffTex ($sameFrameDiffTex) > diffFrameSameTex ($diffFrameSameTex)",
            sameFrameDiffTex > diffFrameSameTex + 0.05f,
        )
        assertTrue(sameFrameDiffTex in 0.78f..1f)
        assertTrue(diffFrameSameTex < 0.78f)
    }

    @Test
    fun `rerankPoolSize bounds finite limits and preserves ResultLimit ALL`() {
        assertEquals(0, HybridSimilarityScorer.rerankPoolSize(0))
        assertEquals(64, HybridSimilarityScorer.rerankPoolSize(10))
        assertEquals(800, HybridSimilarityScorer.rerankPoolSize(200))
        assertEquals(2000, HybridSimilarityScorer.rerankPoolSize(500))
        assertEquals(HybridSimilarityScorer.MAX_RERANK_POOL, HybridSimilarityScorer.rerankPoolSize(1000))
        assertEquals(Int.MAX_VALUE, HybridSimilarityScorer.rerankPoolSize(Int.MAX_VALUE))
    }

    @Test
    fun `non-finite inputs and NaN shape scores sanitize cleanly without throwing`() {
        assertEquals(0f, HybridSimilarityScorer.score(Float.NaN, 0.9f, 0.9f, 0.9f), 1e-6f)
        assertEquals(0.8f, HybridSimilarityScorer.score(0.8f, Float.NaN, 0.9f, 0.9f), 1e-6f)
        assertEquals(0.8f, HybridSimilarityScorer.score(0.8f, Float.POSITIVE_INFINITY, 0.9f, 0.9f), 1e-6f)
        assertEquals(0.8f, HybridSimilarityScorer.score(0.8f, 0.9f, Float.NaN, 0.9f), 1e-6f)
    }

    @Test
    fun `decodeFloat16OrNull safely rejects odd-length and wrong-dim blobs without throwing`() {
        assertNull(VectorMath.decodeFloat16OrNull(ByteArray(3), expectedDim = 2))
        assertNull(VectorMath.decodeFloat16OrNull(ByteArray(10), expectedDim = 4))
        assertNull(VectorMath.decodeFloat16OrNull(ByteArray(0), expectedDim = 4))
        val encoded = VectorMath.encodeFloat16(floatArrayOf(0.5f, -0.5f, 0.5f, 0.5f))
        val decoded = VectorMath.decodeFloat16OrNull(encoded, expectedDim = 4)
        assertTrue(decoded != null && decoded.size == 4)
    }

    @Test
    fun `TopKCollector matches exact topK order with tie-break by id asc`() {
        val collector = VectorMath.TopKCollector(k = 3)
        collector.offer(10L, 0.70f)
        collector.offer(5L, 0.90f)
        collector.offer(2L, 0.90f)
        collector.offer(8L, 0.85f)
        collector.offer(99L, 0.60f)
        val top = collector.toSortedList()
        assertEquals(listOf(2L, 5L, 8L), top.map { it.id })
    }

    @Test
    fun `fingerprint invalidates when stored is missing yet legacy rows exist and tracks custom dim`() {
        assertFalse(EmbeddingFingerprint.invalidatesIndex(null, "v8+abc", existingRowCount = 0))
        assertTrue(EmbeddingFingerprint.invalidatesIndex(null, "v8+abc", existingRowCount = 42))
        val f512 = EmbeddingFingerprint.compute(10, 20, 30, dim = 512, shapeFeatureVersion = ShapeDescriptor.FEATURE_VERSION)
        val f768 = EmbeddingFingerprint.compute(10, 20, 30, dim = 768, shapeFeatureVersion = ShapeDescriptor.FEATURE_VERSION)
        val fShape2 = EmbeddingFingerprint.compute(10, 20, 30, dim = 512, shapeFeatureVersion = "canonical-hog-v2")
        assertTrue(f512 != f768)
        assertTrue(f512 != fShape2)
    }

    @Test
    fun `displayPercent matches bandStart floor contract with zero 79-vs-80 contradiction`() {
        assertEquals(79, SimilarityBands.displayPercent(0.7999f))
        assertEquals(70, SimilarityBands.bandStart(0.7999f))
        assertEquals(80, SimilarityBands.displayPercent(0.80f))
        assertEquals(80, SimilarityBands.bandStart(0.80f))
        assertEquals(100, SimilarityBands.displayPercent(1.0f))
        assertEquals(90, SimilarityBands.bandStart(1.0f))
    }

    @Test
    fun `shape priority blend dominates shape over clip and falls back without sidecar`() {
        val w = HybridSimilarityScorer.SHAPE_PRIORITY_WEIGHT
        // 85% shape, 15% CLIP: a strong outline match beats a tone match.
        val shapeStrong = HybridSimilarityScorer.scoreShapePriority(clipScore = 0.55f, shapeScore = 0.90f)
        val toneStrong = HybridSimilarityScorer.scoreShapePriority(clipScore = 0.95f, shapeScore = 0.50f)
        assertEquals((1f - w) * 0.55f + w * 0.90f, shapeStrong, 1e-4f)
        assertTrue("expected shapeStrong ($shapeStrong) > toneStrong ($toneStrong)", shapeStrong > toneStrong)

        // No shape sidecar: identical to the CLIP score.
        assertEquals(0.72f, HybridSimilarityScorer.scoreShapePriority(0.72f, null), 1e-6f)
        // Non-finite inputs sanitize without throwing (NaN CLIP -> 0 side,
        // shape side still counts).
        val w2 = HybridSimilarityScorer.SHAPE_PRIORITY_WEIGHT
        assertEquals(w2 * 0.8f, HybridSimilarityScorer.scoreShapePriority(Float.NaN, 0.8f), 1e-4f)
        assertEquals(0.6f, HybridSimilarityScorer.scoreShapePriority(0.6f, Float.NaN), 1e-6f)
    }
}
