package com.pocketgallery

import com.pocketgallery.data.embedding.HybridSimilarityScorer
import com.pocketgallery.data.embedding.RotationTolerantMatcher
import com.pocketgallery.data.embedding.ShapeDescriptor
import com.pocketgallery.data.embedding.TextureDescriptor
import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Tests for [RotationTolerantMatcher], the query-side in-plane rotation sweep
 * over the canonical shape/texture sidecars. Covers exact quarter turns,
 * arbitrary-angle interpolation, recovered similarity on rotated objects,
 * false-positive margins against different shapes, and degenerate inputs.
 */
class RotationTolerantMatcherTest {

    private fun renderGlasses(
        shape: String,
        frameRgb: Int = 0x202026,
        bgRgb: Int = 0xF0ECE6,
        w: Int = 160,
        h: Int = 120,
        scale: Float = 1f,
        angleDeg: Float = 0f,
    ): IntArray {
        val pixels = IntArray(w * h) { (0xFF shl 24) or (bgRgb and 0x00FFFFFF) }
        val cx = w * 0.5f
        val cy = h * 0.5f
        val sep = 30f * scale
        val rw = 21f * scale
        val rh = 18f * scale
        val thick = 4.2f * scale
        for (y in 0 until h) {
            for (x in 0 until w) {
                var onFrame = false
                for (side in intArrayOf(-1, 1)) {
                    val lx = x - (cx + side * sep)
                    val ly = y - cy
                    val inRim = when (shape) {
                        "round" -> abs(hypot(lx.toDouble(), ly.toDouble()).toFloat() - minOf(rw, rh)) <= thick * 0.55f
                        "rectangular" -> {
                            val hw = rw * 1.1f
                            val hh = rh * 0.65f
                            (abs(abs(ly) - hh) <= thick * 0.55f && abs(lx) <= hw + thick * 0.5f) ||
                                (abs(abs(lx) - hw) <= thick * 0.55f && abs(ly) <= hh + thick * 0.5f)
                        }
                        else -> false
                    }
                    if (inRim) onFrame = true
                }
                if (abs(x - cx) <= sep * 0.35f && abs(y - (cy - rh * 0.25f)) <= thick * 0.5f) {
                    onFrame = true
                }
                if (onFrame) pixels[y * w + x] = (0xFF shl 24) or (frameRgb and 0x00FFFFFF)
            }
        }
        return if (angleDeg == 0f) pixels else rotateArgb(pixels, w, h, angleDeg, bgRgb)
    }

    /** Bilinear inverse-rotation of an ARGB buffer with uniform background fill. */
    private fun rotateArgb(
        src: IntArray,
        w: Int,
        h: Int,
        angleDeg: Float,
        bgRgb: Int,
    ): IntArray {
        val out = IntArray(w * h) { (0xFF shl 24) or (bgRgb and 0x00FFFFFF) }
        val rad = -Math.toRadians(angleDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val cx = w * 0.5f
        val cy = h * 0.5f
        for (y in 0 until h) {
            for (x in 0 until w) {
                val dx = x + 0.5f - cx
                val dy = y + 0.5f - cy
                val sx = c * dx - s * dy + cx - 0.5f
                val sy = s * dx + c * dy + cy - 0.5f
                val x0 = sx.toInt()
                val y0 = sy.toInt()
                if (x0 < 0 || y0 < 0 || x0 >= w - 1 || y0 >= h - 1) continue
                val fx = sx - x0
                val fy = sy - y0
                val p00 = src[y0 * w + x0]
                val p01 = src[y0 * w + x0 + 1]
                val p10 = src[(y0 + 1) * w + x0]
                val p11 = src[(y0 + 1) * w + x0 + 1]
                fun ch(px: Int, shift: Int) = (px ushr shift) and 0xFF
                val r = ((ch(p00, 16) * (1 - fx) + ch(p01, 16) * fx) * (1 - fy) +
                    (ch(p10, 16) * (1 - fx) + ch(p11, 16) * fx) * fy).roundToInt()
                val g = ((ch(p00, 8) * (1 - fx) + ch(p01, 8) * fx) * (1 - fy) +
                    (ch(p10, 8) * (1 - fx) + ch(p11, 8) * fx) * fy).roundToInt()
                val b = ((ch(p00, 0) * (1 - fx) + ch(p01, 0) * fx) * (1 - fy) +
                    (ch(p10, 0) * (1 - fx) + ch(p11, 0) * fx) * fy).roundToInt()
                out[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    @Test
    fun `quarter turns permute spatial cells and orientation bins exactly`() {
        // Single impulse in top-left cell, orientation bin 0.
        val hog = FloatArray(ShapeDescriptor.DIM)
        hog[0] = 1f
        val r90 = RotationTolerantMatcher.rotateHog(hog, 90f)
        // +90: (cx=0,cy=0) -> (nx=3,ny=0); bin shift 90/180*8 = 4.
        assertEquals(1f, r90[(0 * 4 + 3) * 8 + 4], 1e-5f)
        assertEquals(1f, VectorMath.l2Norm(r90), 1e-5f)

        val r180 = RotationTolerantMatcher.rotateHog(hog, 180f)
        // +180: (0,0) -> (3,3); orientation bins are unsigned [0,pi), so shift 8 == 0.
        assertEquals(1f, r180[(3 * 4 + 3) * 8 + 0], 1e-5f)

        val r270 = RotationTolerantMatcher.rotateHog(hog, 270f)
        assertEquals(1f, r270[(3 * 4 + 0) * 8 + 4], 1e-5f)

        val tex = FloatArray(TextureDescriptor.DIM)
        tex[0] = 1f
        assertEquals(1f, RotationTolerantMatcher.rotateTexture(tex, 90f)[(0 * 2 + 1) * 11], 1e-5f)
        assertEquals(1f, RotationTolerantMatcher.rotateTexture(tex, 180f)[(1 * 2 + 1) * 11], 1e-5f)
        assertEquals(1f, VectorMath.l2Norm(RotationTolerantMatcher.rotateTexture(tex, 45f)), 1e-5f)
    }

    @Test
    fun `arbitrary angles keep descriptors unit norm and finite`() {
        val feat = ShapeDescriptor.extractFromArgb(renderGlasses("round"), 160, 120)
        for (angle in RotationTolerantMatcher.ANGLES_DEG) {
            val hog = RotationTolerantMatcher.rotateHog(feat.vector, angle)
            assertEquals("hog angle=$angle", 1f, VectorMath.l2Norm(hog), 1e-4f)
            assertTrue(hog.all { it.isFinite() })
            val tex = RotationTolerantMatcher.rotateTexture(feat.textureVector!!, angle)
            assertEquals("texture angle=$angle", 1f, VectorMath.l2Norm(tex), 1e-4f)
            assertTrue(tex.all { it.isFinite() })
        }
        assertEquals(
            "upright variant must equal the original descriptor",
            1f,
            VectorMath.dot(feat.vector, RotationTolerantMatcher.hogVariants(feat.vector)[RotationTolerantMatcher.UPRIGHT_INDEX]),
            1e-5f,
        )
    }

    @Test
    fun `rotation sweep recovers shape cosine on in-plane rotated glasses`() {
        val upright = ShapeDescriptor.extractFromArgb(renderGlasses("round"), 160, 120)
        val variants = RotationTolerantMatcher.hogVariants(upright.vector)
        assertTrue("expected localized foreground, got ${upright.foregroundConfidence}", upright.foregroundConfidence > 0.5f)

        for (angle in floatArrayOf(30f, 45f, 60f, 90f, 270f)) {
            val rotated = ShapeDescriptor.extractFromArgb(renderGlasses("round", angleDeg = angle), 160, 120)
            val raw = VectorMath.dot(upright.vector, rotated.vector)
            val best = RotationTolerantMatcher.bestMatch(variants, rotated.vector)
            assertTrue(
                "angle=$angle raw=$raw best=${best.score} (${best.angleDeg} deg)",
                best.score >= 0.72f && best.score > raw + 0.25f,
            )
        }
    }

    @Test
    fun `rotated true match beats different shape negatives under best-of-angles`() {
        val upright = ShapeDescriptor.extractFromArgb(renderGlasses("round"), 160, 120)
        val variants = RotationTolerantMatcher.hogVariants(upright.vector)

        fun bestFor(shape: String, angle: Float): Float {
            val feat = ShapeDescriptor.extractFromArgb(renderGlasses(shape, angleDeg = angle), 160, 120)
            return RotationTolerantMatcher.bestMatch(variants, feat.vector).score
        }
        val true90 = bestFor("round", 90f)
        val true45 = bestFor("round", 45f)
        val rect90 = bestFor("rectangular", 90f)
        val rect0 = bestFor("rectangular", 0f)
        assertTrue("round90 ($true90) vs rect90 ($rect90)", true90 > rect90 + 0.10f)
        assertTrue("round45 ($true45) vs rect90 ($rect90)", true45 > rect90 + 0.05f)
        assertTrue("round90 ($true90) vs rect0 ($rect0)", true90 > rect0 + 0.10f)
    }

    @Test
    fun `hybrid score lifts a 90 degree rotated pair above the similar floor`() {
        val upright = ShapeDescriptor.extractFromArgb(renderGlasses("round"), 160, 120)
        val rotated = ShapeDescriptor.extractFromArgb(renderGlasses("round", angleDeg = 90f), 160, 120)
        val shapeVariants = RotationTolerantMatcher.hogVariants(upright.vector)
        val textureVariants = RotationTolerantMatcher.textureVariants(upright.textureVector!!)
        val pair = RotationTolerantMatcher.bestPair(
            shapeVariants = shapeVariants,
            textureVariants = textureVariants,
            candidateShape = rotated.vector,
            candidateTexture = rotated.textureVector,
        )
        // Measured MobileCLIP cosine for a 90-degree rotated synthetic glasses pair.
        val clipScore = 0.81f
        val before = HybridSimilarityScorer.score(
            clipScore = clipScore,
            shapeScore = VectorMath.dot(upright.vector, rotated.vector),
            sourceForeground = upright.foregroundConfidence,
            candidateForeground = rotated.foregroundConfidence,
            textureScore = VectorMath.dot(upright.textureVector!!, rotated.textureVector!!),
            roiClipScore = null,
        )
        val after = HybridSimilarityScorer.score(
            clipScore = clipScore,
            shapeScore = pair.shapeScore,
            sourceForeground = upright.foregroundConfidence,
            candidateForeground = rotated.foregroundConfidence,
            textureScore = pair.textureScore,
            roiClipScore = null,
        )
        assertTrue("upright-only score should be below floor, got $before", before < 0.78f)
        assertTrue("rotation-tolerant score should clear floor, got $after", after > 0.78f && after > before + 0.20f)
    }

    @Test
    fun `best match never falls below the upright cosine and degenerate inputs stay safe`() {
        val blank = IntArray(160 * 120) { (0xFF shl 24) or 0xFFFFFF }
        val zeroFeat = ShapeDescriptor.extractFromArgb(blank, 160, 120)
        val zeroVariants = RotationTolerantMatcher.hogVariants(zeroFeat.vector)
        assertEquals(0f, RotationTolerantMatcher.bestMatch(zeroVariants, zeroFeat.vector).score, 1e-6f)

        val upright = ShapeDescriptor.extractFromArgb(renderGlasses("round"), 160, 120)
        val variants = RotationTolerantMatcher.hogVariants(upright.vector)
        val rotated = ShapeDescriptor.extractFromArgb(renderGlasses("rectangular", angleDeg = 60f), 160, 120)
        val uprightDot = VectorMath.dot(upright.vector, rotated.vector)
        assertTrue(
            RotationTolerantMatcher.bestMatch(variants, rotated.vector).score >= uprightDot - 1e-6f,
        )
        val pair = RotationTolerantMatcher.bestPair(variants, null, rotated.vector, null)
        assertEquals(null, pair.textureScore)
        assertTrue(pair.shapeScore in 0f..1f)
    }
}
