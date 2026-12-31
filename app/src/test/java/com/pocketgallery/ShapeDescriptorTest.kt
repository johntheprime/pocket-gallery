package com.pocketgallery

import com.pocketgallery.data.embedding.ImagePreprocessor
import com.pocketgallery.data.embedding.ShapeDescriptor
import com.pocketgallery.data.embedding.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Unit, invariance, performance, and regression tests for [ShapeDescriptor]
 * (`canonical-hog-v1`) covering the reported fine-grained eyeglasses case:
 * same frame shape with different texture/color must score higher than
 * different frame shape with identical color/texture.
 */
class ShapeDescriptorTest {

    private fun renderSyntheticGlasses(
        shape: String,
        frameRgb: Int,
        bgRgb: Int,
        w: Int = 160,
        h: Int = 120,
        dx: Float = 0f,
        dy: Float = 0f,
        scale: Float = 1f,
        striped: Boolean = false,
    ): IntArray {
        val pixels = IntArray(w * h) { (0xFF shl 24) or (bgRgb and 0x00FFFFFF) }
        val cx = w * 0.5f + dx
        val cy = h * 0.5f + dy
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
                        "round" -> {
                            val r = hypot(lx.toDouble(), ly.toDouble()).toFloat()
                            val rad = minOf(rw, rh)
                            abs(r - rad) <= thick * 0.55f
                        }
                        "rectangular" -> {
                            val hw = rw * 1.1f
                            val hh = rh * 0.65f
                            val onH = abs(abs(ly) - hh) <= thick * 0.55f && abs(lx) <= hw + thick * 0.5f
                            val onV = abs(abs(lx) - hw) <= thick * 0.55f && abs(ly) <= hh + thick * 0.5f
                            onH || onV
                        }
                        "cat_eye" -> {
                            // Upswept outer corner triangle-ish contour
                            val ox = lx * side
                            val topY = -rh * (0.45f + 0.55f * ((ox + rw) / (2f * rw)).coerceIn(0f, 1f))
                            val botY = rh * (0.65f - 0.15f * abs(ox / rw))
                            val onTop = abs(ly - topY) <= thick * 0.6f && abs(lx) <= rw * 1.15f
                            val onBot = abs(ly - botY) <= thick * 0.55f && abs(lx) <= rw * 0.9f
                            val onOuter = abs(ox - rw * 1.05f) <= thick * 0.55f && ly in topY..botY * 0.4f
                            onTop || onBot || onOuter
                        }
                        else -> false
                    }
                    if (inRim) onFrame = true
                }
                // Bridge bar
                if (abs(x - cx) <= sep * 0.35f && abs(y - (cy - rh * 0.25f)) <= thick * 0.5f) {
                    onFrame = true
                }
                if (onFrame) {
                    val col = if (striped && ((x + y) / 4) % 2 == 0) {
                        val r = (((frameRgb ushr 16) and 0xFF) * 0.55f).toInt()
                        val g = (((frameRgb ushr 8) and 0xFF) * 0.55f).toInt()
                        val b = ((frameRgb and 0xFF) * 0.55f).toInt()
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    } else {
                        (0xFF shl 24) or (frameRgb and 0x00FFFFFF)
                    }
                    pixels[y * w + x] = col
                }
            }
        }
        return pixels
    }

    @Test
    fun `descriptor has expected 128d unit norm and float16 roundtrip accuracy`() {
        val img = renderSyntheticGlasses("round", frameRgb = 0x202020, bgRgb = 0xF0F0F0)
        val feat = ShapeDescriptor.extractFromArgb(img, 160, 120)
        assertEquals(ShapeDescriptor.DIM, feat.vector.size)
        assertEquals(1f, VectorMath.l2Norm(feat.vector), 1e-4f)
        assertTrue("expected localized foreground, got ${feat.foregroundConfidence}", feat.foregroundConfidence > 0.6f)
        val rt = VectorMath.decodeFloat16OrNull(VectorMath.encodeFloat16(feat.vector), ShapeDescriptor.DIM)!!
        assertTrue(VectorMath.cosine(feat.vector, rt) > 0.999f)
    }

    @Test
    fun `same glasses frame shape across different colors and textures ranks ahead of different frame shape with same color`() {
        val roundBlack = ShapeDescriptor.extractFromArgb(
            renderSyntheticGlasses("round", frameRgb = 0x1E1E22, bgRgb = 0xEFECE6, dx = -4f, scale = 0.92f),
            160, 120,
        )
        val roundGoldStriped = ShapeDescriptor.extractFromArgb(
            renderSyntheticGlasses("round", frameRgb = 0xD4AF37, bgRgb = 0xEAECEF, dx = 6f, dy = -3f, scale = 1.05f, striped = true),
            160, 120,
        )
        val rectBlack = ShapeDescriptor.extractFromArgb(
            renderSyntheticGlasses("rectangular", frameRgb = 0x1E1E22, bgRgb = 0xEFECE6, dx = -2f, scale = 0.96f),
            160, 120,
        )
        val catBlack = ShapeDescriptor.extractFromArgb(
            renderSyntheticGlasses("cat_eye", frameRgb = 0x1E1E22, bgRgb = 0xEFECE6, dx = 2f, scale = 0.98f),
            160, 120,
        )

        val sameShapeDiffColor = VectorMath.dot(roundBlack.vector, roundGoldStriped.vector)
        val diffShapeSameColorRect = VectorMath.dot(roundBlack.vector, rectBlack.vector)
        val diffShapeSameColorCat = VectorMath.dot(roundBlack.vector, catBlack.vector)

        assertTrue(
            "same-frame/diff-color ($sameShapeDiffColor) must beat rect/same-color ($diffShapeSameColorRect)",
            sameShapeDiffColor > diffShapeSameColorRect + 0.08f,
        )
        assertTrue(
            "same-frame/diff-color ($sameShapeDiffColor) must beat cat-eye/same-color ($diffShapeSameColorCat)",
            sameShapeDiffColor > diffShapeSameColorCat + 0.08f,
        )
    }

    @Test
    fun `full-bleed gradient landscape gets lower foreground confidence than localized object`() {
        val w = 160; val h = 120
        val sky = IntArray(w * h) { idx ->
            val y = idx / w
            val t = y.toFloat() / h
            val r = (50 + 180 * t).toInt()
            val g = (90 + 110 * (1f - t)).toInt()
            val b = (220 - 140 * t).toInt()
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val landscape = ShapeDescriptor.extractFromArgb(sky, w, h)
        val glasses = ShapeDescriptor.extractFromArgb(
            renderSyntheticGlasses("rectangular", frameRgb = 0x203080, bgRgb = 0xF2F2F2),
            w, h,
        )
        assertTrue(
            "landscape fg=${landscape.foregroundConfidence} should be well below glasses fg=${glasses.foregroundConfidence}",
            landscape.foregroundConfidence < 0.35f && glasses.foregroundConfidence > 0.65f,
        )
    }

    @Test
    fun `localized object emits valid normalized roi bounds while full-bleed scenes do not`() {
        val glasses = ShapeDescriptor.extractFromArgb(
            renderSyntheticGlasses("round", frameRgb = 0x202020, bgRgb = 0xF0F0F0),
            160, 120,
        )
        val bounds = glasses.roiBounds
        assertTrue("expected roiBounds on a localized object", bounds != null)
        requireNotNull(bounds)
        assertEquals(4, bounds.size)
        assertTrue(bounds.all { it.isFinite() && it in 0f..1f })
        assertTrue("box must be ordered: ${bounds.toList()}", bounds[0] < bounds[2] && bounds[1] < bounds[3])
        // The synthetic frame is centered, so the box must cover the center.
        assertTrue(bounds[0] <= 0.5f && bounds[2] >= 0.5f && bounds[1] <= 0.5f && bounds[3] >= 0.5f)

        // Full-bleed gradient sky has no localized foreground: the engine
        // gates the ROI CLIP pass on foregroundConfidence anyway, but a null
        // box makes that skip unconditional.
        val w = 160; val h = 120
        val sky = IntArray(w * h) { idx ->
            val y = idx / w
            val t = y.toFloat() / h
            val r = (50 + 180 * t).toInt()
            val g = (90 + 110 * (1f - t)).toInt()
            val b = (220 - 140 * t).toInt()
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val landscape = ShapeDescriptor.extractFromArgb(sky, w, h)
        assertTrue(
            "expected no roiBounds below the foreground gate (fg=${landscape.foregroundConfidence})",
            landscape.foregroundConfidence < 0.5f || landscape.roiBounds == null,
        )
    }

    @Test
    fun `orientArgb rotates 90 degrees clockwise accurately`() {
        // 2x1: [red, blue] rotated 90 CW -> 1x2: [red, blue] top-to-bottom
        val src = intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt())
        val rot = ImagePreprocessor.orientArgb(src, width = 2, height = 1, exifOrientation = ImagePreprocessor.ORIENTATION_ROTATE_90)
        assertEquals(1, rot.width)
        assertEquals(2, rot.height)
        assertEquals(0xFFFF0000.toInt(), rot.pixels[0])
        assertEquals(0xFF0000FF.toInt(), rot.pixels[1])
    }

    @Test
    fun `normalizeArgb composites transparent pixels deterministically over white`() {
        // Fully transparent black (0x00000000) -> white (1.0, 1.0, 1.0)
        val out = ImagePreprocessor.normalizeArgb(
            pixels = intArrayOf(0x00000000),
            width = 1,
            height = 1,
            cropX = 0,
            cropY = 0,
            cropSize = 1,
        )
        assertEquals(1f, out[0], 1e-5f)
        assertEquals(1f, out[1], 1e-5f)
        assertEquals(1f, out[2], 1e-5f)
    }

    @Test
    fun `descriptor extraction on 80x60 work buffer stays fast on JVM`() {
        val (nw, nh) = ShapeDescriptor.workDimensions(1600, 1200)
        val img = renderSyntheticGlasses("round", frameRgb = 0x202020, bgRgb = 0xF0F0F0, w = nw, h = nh, scale = 0.5f)
        // Warmup JIT before timing
        repeat(150) { ShapeDescriptor.extractFromArgb(img, nw, nh) }
        val runs = 100
        val t0 = System.nanoTime()
        repeat(runs) { ShapeDescriptor.extractFromArgb(img, nw, nh) }
        val avgMs = (System.nanoTime() - t0) / 1_000_000.0 / runs
        println("ShapeDescriptor 80x60 JVM avg=${String.format("%.3f", avgMs)}ms")
        assertTrue("expected fast extraction (< 25 ms/img on busy JVM), got ${avgMs}ms", avgMs < 25.0)
    }

    @Test
    fun `tiny 1x1 and 2x2 images and uniform transparent buffers never crash or produce NaN`() {
        for ((w, h, px) in listOf(
            Triple(1, 1, intArrayOf(0x00000000)),
            Triple(2, 2, IntArray(4) { 0xFFFFFFFF.toInt() }),
            Triple(3, 1, intArrayOf(0xFF102030.toInt(), 0xFF405060.toInt(), 0xFF708090.toInt())),
        )) {
            val feat = ShapeDescriptor.extractFromArgb(px, w, h)
            assertEquals(ShapeDescriptor.DIM, feat.vector.size)
            assertTrue(feat.foregroundConfidence in 0f..1f)
            assertTrue(feat.vector.all { it.isFinite() })
        }
    }

    @Test
    fun `applyExifOrientation handles all 8 EXIF orientation codes cleanly`() {
        val src = intArrayOf(
            0xFFFF0000.toInt(), 0xFF00FF00.toInt(),
            0xFF0000FF.toInt(), 0xFFFFFF00.toInt(),
            0xFFFF00FF.toInt(), 0xFF00FFFF.toInt(),
        )
        for (code in 1..8) {
            val out = ImagePreprocessor.orientArgb(src, width = 2, height = 3, exifOrientation = code)
            if (code in 5..8) {
                assertEquals(3, out.width)
                assertEquals(2, out.height)
            } else {
                assertEquals(2, out.width)
                assertEquals(3, out.height)
            }
            assertEquals(6, out.pixels.size)
            assertEquals(src.toSet(), out.pixels.toSet())
        }
    }
}
