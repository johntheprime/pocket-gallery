package com.pocketgallery

import com.google.gson.Gson
import com.pocketgallery.data.embedding.HybridSimilarityScorer
import com.pocketgallery.data.embedding.ShapeDescriptor
import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.zip.GZIPInputStream

/**
 * Verifies exact cross-language numerical parity between the Python benchmark
 * reference (`scripts/benchmark-similarity.py --export-parity-json`) and the
 * shipped Kotlin implementation (`ShapeDescriptor` + `HybridSimilarityScorer`).
 */
class ShapeDescriptorParityTest {

    private data class ParitySample(
        val sample_id: String,
        val width: Int,
        val height: Int,
        val rgb_hex: String,
        val foreground_confidence: Float,
        val vector: List<Float>,
    )

    private data class ParityFixture(
        val feature_version: String,
        val samples: List<ParitySample>,
    )

    private fun loadFixture(): ParityFixture {
        val stream = javaClass.classLoader!!.getResourceAsStream("shape_parity_fixture.json.gz")
        assertNotNull("shape_parity_fixture.json.gz missing from test resources", stream)
        val json = GZIPInputStream(stream!!).bufferedReader(Charsets.UTF_8).use { it.readText() }
        return Gson().fromJson(json, ParityFixture::class.java)
    }

    private fun hexRgbToArgb(hex: String, count: Int): IntArray {
        val out = IntArray(count)
        for (i in 0 until count) {
            val o = i * 6
            val r = hex.substring(o, o + 2).toInt(16)
            val g = hex.substring(o + 2, o + 4).toInt(16)
            val b = hex.substring(o + 4, o + 6).toInt(16)
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    @Test
    fun `Kotlin ShapeDescriptor matches Python benchmark reference across all categories`() {
        val fixture = loadFixture()
        assertEquals(ShapeDescriptor.FEATURE_VERSION, fixture.feature_version)
        assertTrue(fixture.samples.size >= 6)

        val kotlinFeatures = mutableMapOf<String, ShapeDescriptor.ShapeFeature>()
        for (s in fixture.samples) {
            val argb = hexRgbToArgb(s.rgb_hex, s.width * s.height)
            val feat = ShapeDescriptor.extractFromArgb(argb, s.width, s.height)
            kotlinFeatures[s.sample_id] = feat

            assertEquals(
                "fg_conf mismatch on ${s.sample_id}",
                s.foreground_confidence,
                feat.foregroundConfidence,
                2e-3f,
            )

            // Match float16 storage roundtrip used by both Android Room DB and Python benchmark.
            val encoded = VectorMath.encodeFloat16(feat.vector)
            val decoded = VectorMath.normalize(VectorMath.decodeFloat16(encoded))
            val expected = s.vector.toFloatArray()
            val cos = VectorMath.dot(decoded, expected)
            assertTrue(
                "shape vector cosine drift on ${s.sample_id}: cos=$cos",
                cos >= 0.999f,
            )
        }

        // Verify key domain invariants on real corpus samples:
        val roundTort = kotlinFeatures.getValue("test_gl_round_tortoiseshell")
        val roundSilv = kotlinFeatures.getValue("test_gl_round_silver_wire")
        val rectTort = kotlinFeatures.getValue("test_gl_rectangular_tortoiseshell")
        val scene = kotlinFeatures.getValue("test_sc_10_v0")
        val screenshot = kotlinFeatures.getValue("test_ss_bank_white_0")

        assertTrue("glasses fg_conf should be > 0.55", roundTort.foregroundConfidence > 0.55f)
        assertTrue("screenshot fg_conf should be < 0.25", screenshot.foregroundConfidence < 0.25f)
        assertTrue("scene fg_conf should be < 0.55", scene.foregroundConfidence < 0.55f)

        val shapeSameFrame = VectorMath.dot(roundTort.vector, roundSilv.vector)
        val shapeDiffFrame = VectorMath.dot(roundTort.vector, rectTort.vector)
        assertTrue(
            "same-frame diff-texture ($shapeSameFrame) should beat diff-frame same-texture ($shapeDiffFrame)",
            shapeSameFrame > shapeDiffFrame,
        )

        // Verify HybridSimilarityScorer flips CLIP ranking on this exact pair when CLIP favors texture
        val hybridSame = HybridSimilarityScorer.score(
            clipScore = 0.78f,
            shapeScore = shapeSameFrame,
            sourceForeground = roundTort.foregroundConfidence,
            candidateForeground = roundSilv.foregroundConfidence,
        )
        val hybridDiff = HybridSimilarityScorer.score(
            clipScore = 0.80f,
            shapeScore = shapeDiffFrame,
            sourceForeground = roundTort.foregroundConfidence,
            candidateForeground = rectTort.foregroundConfidence,
        )
        assertTrue(
            "hybrid same-frame ($hybridSame) should beat hybrid diff-frame ($hybridDiff)",
            hybridSame > hybridDiff,
        )
    }
}
