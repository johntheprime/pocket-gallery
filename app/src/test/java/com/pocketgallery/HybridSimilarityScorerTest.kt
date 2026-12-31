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

    // ------------------------------------------------------------------
    // Texture channel (F111, roi-color-hsv-v1) — cascade semantics.
    // ------------------------------------------------------------------

    @Test
    fun `texture channel decides the hard-pair order when shape is ambiguous`() {
        // Shape and CLIP tie both pairs; only the texture channel differs:
        // same-frame diff-texture must end BELOW diff-frame same-texture's
        // texture match ordering, i.e. the texture match wins here.
        val pos = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = 0.80f,
            sourceForeground = 0.90f,
            candidateForeground = 0.90f,
            textureScore = 0.25f,
        )
        val neg = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = 0.80f,
            sourceForeground = 0.90f,
            candidateForeground = 0.90f,
            textureScore = 0.90f,
        )
        assertTrue(
            "same-tone match ($neg) must outrank tone mismatch ($pos)",
            neg > pos + 0.05f,
        )

        // Cascade math: effShape = 0.65 * 1.0, effTex = 0.45 * 0.35 * 1.0.
        val breakdown = HybridSimilarityScorer.scoreWithBreakdown(
            clipScore = 0.78f,
            shapeScore = 0.80f,
            sourceForeground = 0.90f,
            candidateForeground = 0.90f,
            textureScore = 0.25f,
        )
        assertEquals(HybridSimilarityScorer.MAX_SHAPE_WEIGHT, breakdown.effectiveShapeWeight, 1e-5f)
        assertEquals(
            HybridSimilarityScorer.MAX_TEXTURE_WEIGHT * (1f - HybridSimilarityScorer.MAX_SHAPE_WEIGHT),
            breakdown.effectiveTextureWeight,
            1e-5f,
        )
        val shapeBlend = 0.35f * 0.78f + 0.65f * 0.80f
        val expected = (1f - breakdown.effectiveTextureWeight) * shapeBlend +
            breakdown.effectiveTextureWeight * 0.25f
        assertEquals(expected, pos, 1e-4f)
    }

    @Test
    fun `texture null preserves the exact pre-F111 shape-blend behavior`() {
        val legacy = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = 0.89f,
            sourceForeground = 0.90f,
            candidateForeground = 0.88f,
        )
        val expected = 0.35f * 0.78f + 0.65f * 0.89f
        assertEquals(expected, legacy, 1e-5f)
    }

    @Test
    fun `texture is gated by foreground and clip ramps like the shape channel`() {
        // Low foreground (screenshots/scenes): texture must be ignored.
        val lowFg = HybridSimilarityScorer.score(
            clipScore = 0.92f,
            shapeScore = null,
            sourceForeground = 0.15f,
            candidateForeground = 0.20f,
            textureScore = 0.99f,
        )
        assertEquals(0.92f, lowFg, 1e-6f)
        // Below the CLIP gate: texture must be ignored.
        val lowClip = HybridSimilarityScorer.score(
            clipScore = 0.42f,
            shapeScore = 0.90f,
            sourceForeground = 0.95f,
            candidateForeground = 0.95f,
            textureScore = 0.99f,
        )
        assertEquals(0.42f, lowClip, 1e-6f)
    }

    @Test
    fun `texture NaN or infinite sanitizes to a no-op without throwing`() {
        val clean = HybridSimilarityScorer.score(
            clipScore = 0.80f,
            shapeScore = 0.85f,
            sourceForeground = 0.9f,
            candidateForeground = 0.9f,
            textureScore = null,
        )
        assertEquals(clean, HybridSimilarityScorer.score(0.80f, 0.85f, 0.9f, 0.9f, Float.NaN), 1e-6f)
        assertEquals(clean, HybridSimilarityScorer.score(0.80f, 0.85f, 0.9f, 0.9f, Float.POSITIVE_INFINITY), 1e-6f)
        val breakdown = HybridSimilarityScorer.scoreWithBreakdown(0.80f, 0.85f, 0.9f, 0.9f, Float.NaN)
        assertNull(breakdown.textureScore)
        assertEquals(0f, breakdown.effectiveTextureWeight, 1e-6f)
    }

    // ------------------------------------------------------------------
    // ROI CLIP second pass (F112, roi-clip-v1) — cascade semantics.
    // ------------------------------------------------------------------

    @Test
    fun `roi clip pass promotes same-frame pairs without touching legacy paths`() {
        // ROI CLIP of the cropped object is much closer for the same frame.
        val sameFrame = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = 0.80f,
            sourceForeground = 0.90f,
            candidateForeground = 0.90f,
            roiClipScore = 0.90f,
        )
        val diffFrame = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = 0.80f,
            sourceForeground = 0.90f,
            candidateForeground = 0.90f,
            roiClipScore = 0.60f,
        )
        assertTrue(
            "roi-similar ($sameFrame) must outrank roi-different ($diffFrame)",
            sameFrame > diffFrame + 0.05f,
        )

        // Missing ROI vector: bit-identical to the texture-era blend.
        val noRoi = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = 0.80f,
            sourceForeground = 0.90f,
            candidateForeground = 0.90f,
        )
        assertEquals(
            noRoi,
            HybridSimilarityScorer.score(0.78f, 0.80f, 0.9f, 0.9f, textureScore = null, roiClipScore = null),
            1e-6f,
        )
        assertTrue(noRoi < sameFrame)

        // Cascade math with every ramp open (shape + ROI only, no texture):
        // effShape = 0.65, effTex = 0 (no texture score),
        // effRoi = 0.60 * (1 - 0.65 - 0).
        val breakdown = HybridSimilarityScorer.scoreWithBreakdown(
            clipScore = 0.78f,
            shapeScore = 0.80f,
            sourceForeground = 0.90f,
            candidateForeground = 0.90f,
            roiClipScore = 0.90f,
        )
        val effRoi = HybridSimilarityScorer.MAX_ROI_WEIGHT * (1f - HybridSimilarityScorer.MAX_SHAPE_WEIGHT)
        assertEquals(0f, breakdown.effectiveTextureWeight, 1e-5f)
        assertEquals(effRoi, breakdown.effectiveRoiWeight, 1e-5f)
        val afterShape = 0.35f * 0.78f + 0.65f * 0.80f
        assertEquals((1f - effRoi) * afterShape + effRoi * 0.90f, breakdown.finalScore, 1e-4f)
    }

    @Test
    fun `roi pass is gated by foreground and clip ramps and sanitizes NaN`() {
        assertEquals(
            0.92f,
            HybridSimilarityScorer.score(0.92f, null, 0.15f, 0.20f, roiClipScore = 0.99f),
            1e-6f,
        )
        assertEquals(
            0.42f,
            HybridSimilarityScorer.score(0.42f, 0.90f, 0.95f, 0.95f, roiClipScore = 0.99f),
            1e-6f,
        )
        val clean = HybridSimilarityScorer.score(0.80f, 0.85f, 0.9f, 0.9f)
        assertEquals(clean, HybridSimilarityScorer.score(0.80f, 0.85f, 0.9f, 0.9f, roiClipScore = Float.NaN), 1e-6f)
        val breakdown = HybridSimilarityScorer.scoreWithBreakdown(0.80f, 0.85f, 0.9f, 0.9f, roiClipScore = Float.NaN)
        assertNull(breakdown.roiClipScore)
        assertEquals(0f, breakdown.effectiveRoiWeight, 1e-6f)
    }

    @Test
    fun `all three channels together stay bounded in 0-1 with clip anchor positive`() {
        val breakdown = HybridSimilarityScorer.scoreWithBreakdown(
            clipScore = 0.70f,
            shapeScore = 1f,
            sourceForeground = 0.95f,
            candidateForeground = 0.95f,
            textureScore = 1f,
            roiClipScore = 1f,
        )
        assertTrue(breakdown.finalScore in 0f..1f)
        assertTrue(
            "clip anchor must stay positive, got ${1f - breakdown.effectiveShapeWeight - breakdown.effectiveTextureWeight - breakdown.effectiveRoiWeight}",
            breakdown.effectiveShapeWeight + breakdown.effectiveTextureWeight + breakdown.effectiveRoiWeight < 1f,
        )
    }
}
