package com.pocketgallery

import com.pocketgallery.data.embedding.TextureDescriptor
import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit and invariance tests for [TextureDescriptor] (`roi-color-hsv-v1`),
 * the ROI color/texture channel that separates "same frame shape, different
 * texture" from "different frame shape, same texture" in Find-similar.
 */
class TextureDescriptorTest {

    private fun rgb(r: Float, g: Float, b: Float): FloatArray = floatArrayOf(r, g, b)

    /** Solid-color ROI of [size]x[size]. */
    private fun solid(color: Triple<Float, Float, Float>, size: Int = 64): FloatArray =
        FloatArray(size * size * 3) { i ->
            when (i % 3) {
                0 -> color.first
                1 -> color.second
                else -> color.third
            }
        }

    private fun extract(buf: FloatArray, size: Int = 64): FloatArray =
        TextureDescriptor.extractFromRoi(buf, size)

    @Test
    fun `descriptor is 44d unit normalized with stable float16 roundtrip`() {
        val gold = extract(solid(Triple(0.83f, 0.69f, 0.22f)))
        assertEquals(TextureDescriptor.DIM, gold.size)
        assertEquals(1f, VectorMath.l2Norm(gold), 1e-4f)
        val rt = VectorMath.decodeFloat16OrNull(
            VectorMath.encodeFloat16(gold),
            TextureDescriptor.DIM,
        )!!
        assertTrue(VectorMath.cosine(gold, rt) > 0.999f)
    }

    @Test
    fun `matte black vs gold and blue vs green are well separated`() {
        val matteBlack = extract(solid(Triple(0.12f, 0.12f, 0.13f)))
        val gold = extract(solid(Triple(0.83f, 0.69f, 0.22f)))
        val cobalt = extract(solid(Triple(0.15f, 0.35f, 0.85f)))
        val emerald = extract(solid(Triple(0.10f, 0.65f, 0.35f)))

        assertTrue(
            "matte black vs gold should be far apart",
            VectorMath.cosine(matteBlack, gold) < 0.5f,
        )
        assertTrue(
            "blue vs green should be clearly separated",
            VectorMath.cosine(cobalt, emerald) < 0.75f,
        )
    }

    @Test
    fun `same tone different lighting scores far higher than different tone`() {
        // Same hue under exposure jitter (scale + slight channel shift).
        val navy = extract(solid(Triple(0.15f, 0.25f, 0.70f)))
        val navyBright = extract(solid(Triple(0.28f, 0.42f, 0.88f)))
        val sameTone = VectorMath.cosine(navy, navyBright)

        val rust = extract(solid(Triple(0.72f, 0.28f, 0.18f)))
        val diffTone = VectorMath.cosine(navy, rust)

        assertTrue(
            "same tone ($sameTone) must beat different tone ($diffTone)",
            sameTone > diffTone + 0.35f,
        )
    }

    @Test
    fun `rotation invariance holds for a uniform mixed-color texture`() {
        val size = 64
        val cobalt = rgb(0.15f, 0.35f, 0.85f)
        val gold = rgb(0.83f, 0.69f, 0.22f)
        // Fine 8px stripes: every 32px quadrant holds the exact same 50/50
        // mixture, so the 2x2 spatial cells cannot break rotation invariance.
        val buf = FloatArray(size * size * 3)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val c = if ((x / 8) % 2 == 0) cobalt else gold
                val off = (y * size + x) * 3
                buf[off] = c[0]
                buf[off + 1] = c[1]
                buf[off + 2] = c[2]
            }
        }
        // 90-degree rotation: transpose + mirror.
        val rot = FloatArray(size * size * 3)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val src = ((size - 1 - x) * size + y) * 3
                val dst = (y * size + x) * 3
                rot[dst] = buf[src]
                rot[dst + 1] = buf[src + 1]
                rot[dst + 2] = buf[src + 2]
            }
        }
        val cos = VectorMath.cosine(extract(buf), extract(rot))
        assertTrue("expected rotation invariance, got cos=$cos", cos > 0.97f)
    }

    @Test
    fun `degenerate buffers never crash or produce NaN`() {
        for (size in intArrayOf(1, 2, 3)) {
            val solid = FloatArray(size * size * 3) // solid black
            val desc = extract(solid, size)
            assertEquals(TextureDescriptor.DIM, desc.size)
            assertTrue(desc.all { it.isFinite() })
        }
        val white = extract(rgb(1f, 1f, 1f), 1)
        assertTrue(white.all { it.isFinite() })
        // Pure black has zero chroma AND zero value: all-zero vector is valid
        // (dot products with it are neutral 0) and never NaN.
        assertEquals(0f, VectorMath.l2Norm(extract(FloatArray(4 * 4 * 3), 4)), 1e-6f)
    }

    @Test
    fun `striped two-color texture keeps both hues visible unlike solid`() {
        val size = 64
        val cobalt = rgb(0.15f, 0.35f, 0.85f)
        val gold = rgb(0.83f, 0.69f, 0.22f)
        val striped = FloatArray(size * size * 3)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val c = if ((x / 4) % 2 == 0) cobalt else gold
                val off = (y * size + x) * 3
                striped[off] = c[0]
                striped[off + 1] = c[1]
                striped[off + 2] = c[2]
            }
        }
        val stripedDesc = extract(striped)
        val solidBlue = extract(solid(Triple(0.15f, 0.35f, 0.85f)))
        val solidGold = extract(solid(Triple(0.83f, 0.69f, 0.22f)))
        // A solid color should NOT match a 50/50 striped texture well, while
        // each pure component is even further from the opposite solid.
        val cosVsBlue = VectorMath.cosine(stripedDesc, solidBlue)
        val cosVsGold = VectorMath.cosine(stripedDesc, solidGold)
        assertTrue(
            "striped must differ from both solids (blue=$cosVsBlue gold=$cosVsGold)",
            cosVsBlue < 0.80f && cosVsGold < 0.80f,
        )
    }
}
