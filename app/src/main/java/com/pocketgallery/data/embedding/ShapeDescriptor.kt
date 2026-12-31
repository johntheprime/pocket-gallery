package com.pocketgallery.data.embedding

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure-Kotlin, offline canonical foreground-ROI shape descriptor (`canonical-hog-v1`).
 *
 * Extracts a compact 128-dimensional L2-normalized multi-channel gradient-orientation
 * histogram (4x4 spatial cells x 8 unsigned orientation bins) from a foreground-centered,
 * scale-normalized 64x64 ROI, plus a [foregroundConfidence] in `[0, 1]` that estimates
 * whether the image depicts a localized foreground object (e.g. eyewear, mug, product)
 * versus a full-bleed landscape or UI screenshot.
 *
 * Design properties:
 * - Zero extra ONNX inference and zero APK size increase (pure Kotlin math on an 80px
 *   downsampled buffer derived from the already-decoded bitmap).
 * - Multi-channel (max-across-RGB) Sobel gradients preserve isoluminant colored frames,
 *   while unsigned `[0, pi)` orientation angles ignore color polarity (light-on-dark vs
 *   dark-on-light frames yield matching contours).
 * - Global L2 normalization avoids amplifying empty/noisy background cells.
 * - Framework-free so Android and JVM unit/parity tests execute identical code.
 */
object ShapeDescriptor {

    const val FEATURE_VERSION = "canonical-hog-v1"
    const val WORK_SIZE = 80
    const val OUT_SIZE = 64
    const val CELLS = 4
    const val BINS = 8
    const val DIM = CELLS * CELLS * BINS // 128

    data class ShapeFeature(
        val vector: FloatArray,
        val foregroundConfidence: Float,
        /**
         * Color/texture descriptor over the SAME canonical ROI
         * ([TextureDescriptor], `roi-color-hsv-v1`), or null when the caller
         * builds a legacy feature without it.
         */
        val textureVector: FloatArray? = null,
        /**
         * Foreground ROI as normalized `[left, top, right, bottom]` within the
         * EXIF-upright image (work-buffer coordinates are aspect-preserving, so
         * multiplying by the upright width/height maps directly onto pixels),
         * or null when no localized foreground was found. Lets callers run a
         * second CLIP pass restricted to the object.
         */
        val roiBounds: FloatArray? = null,
        val featureVersion: String = FEATURE_VERSION,
    )

    /** Target aspect-preserving dimensions whose long side is [WORK_SIZE]. */
    fun workDimensions(srcWidth: Int, srcHeight: Int): Pair<Int, Int> {
        require(srcWidth > 0 && srcHeight > 0) { "Invalid size: ${srcWidth}x$srcHeight" }
        val scale = WORK_SIZE.toFloat() / max(srcWidth, srcHeight).toFloat()
        val nw = max(8, (srcWidth * scale).roundToInt())
        val nh = max(8, (srcHeight * scale).roundToInt())
        return nw to nh
    }

    /**
     * Extracts [ShapeFeature] from an ARGB_8888 pixel buffer ([width] x [height]).
     * Callers may pass either a full-resolution bitmap or a pre-downsampled buffer
     * sized via [workDimensions]; large inputs are bilinearly downsampled internally.
     */
    fun extractFromArgb(argb: IntArray, width: Int, height: Int): ShapeFeature {
        require(width > 0 && height > 0) { "Invalid size: ${width}x$height" }
        require(argb.size >= width * height) { "Buffer too small: ${argb.size} < ${width * height}" }

        val (nw, nh) = if (max(width, height) > WORK_SIZE || width < 8 || height < 8) {
            workDimensions(width, height)
        } else {
            width to height
        }

        // Convert to interleaved RGB float32 in [0, 1], compositing translucent pixels over white.
        val rgb = if (nw == width && nh == height) {
            argbToRgbFloat(argb, width, height)
        } else {
            val full = argbToRgbFloat(argb, width, height)
            bilinearResizeRgb(full, width, height, nw, nh)
        }

        val rgbSmooth = boxBlur3x3(rgb, nw, nh)

        // Border mean & mean absolute deviation across all 4 perimeter edges.
        val borderCount = 2 * nw + 2 * nh
        var topR = 0f; var topG = 0f; var topB = 0f
        var botR = 0f; var botG = 0f; var botB = 0f
        var leftR = 0f; var leftG = 0f; var leftB = 0f
        var rightR = 0f; var rightG = 0f; var rightB = 0f

        for (x in 0 until nw) {
            val tOff = x * 3
            topR += rgbSmooth[tOff]; topG += rgbSmooth[tOff + 1]; topB += rgbSmooth[tOff + 2]
            val bOff = ((nh - 1) * nw + x) * 3
            botR += rgbSmooth[bOff]; botG += rgbSmooth[bOff + 1]; botB += rgbSmooth[bOff + 2]
        }
        for (y in 0 until nh) {
            val lOff = (y * nw) * 3
            leftR += rgbSmooth[lOff]; leftG += rgbSmooth[lOff + 1]; leftB += rgbSmooth[lOff + 2]
            val rOff = (y * nw + (nw - 1)) * 3
            rightR += rgbSmooth[rOff]; rightG += rgbSmooth[rOff + 1]; rightB += rgbSmooth[rOff + 2]
        }
        val bgR = (topR + botR + leftR + rightR) / borderCount
        val bgG = (topG + botG + leftG + rightG) / borderCount
        val bgB = (topB + botB + leftB + rightB) / borderCount

        var devR = 0f
        var devG = 0f
        var devB = 0f
        for (x in 0 until nw) {
            val tOff = x * 3
            devR += abs(rgbSmooth[tOff] - bgR)
            devG += abs(rgbSmooth[tOff + 1] - bgG)
            devB += abs(rgbSmooth[tOff + 2] - bgB)
            val bOff = ((nh - 1) * nw + x) * 3
            devR += abs(rgbSmooth[bOff] - bgR)
            devG += abs(rgbSmooth[bOff + 1] - bgG)
            devB += abs(rgbSmooth[bOff + 2] - bgB)
        }
        for (y in 0 until nh) {
            val lOff = (y * nw) * 3
            devR += abs(rgbSmooth[lOff] - bgR)
            devG += abs(rgbSmooth[lOff + 1] - bgG)
            devB += abs(rgbSmooth[lOff + 2] - bgB)
            val rOff = (y * nw + (nw - 1)) * 3
            devR += abs(rgbSmooth[rOff] - bgR)
            devG += abs(rgbSmooth[rOff + 1] - bgG)
            devB += abs(rgbSmooth[rOff + 2] - bgB)
        }
        devR /= borderCount
        devG /= borderCount
        devB /= borderCount

        val tbDrift = norm3(
            topR / nw - botR / nw,
            topG / nw - botG / nw,
            topB / nw - botB / nw,
        )
        val lrDrift = norm3(
            leftR / nh - rightR / nh,
            leftG / nh - rightG / nh,
            leftB / nh - rightB / nh,
        )
        val edgeDrift = max(tbDrift, lrDrift)
        val borderDev = norm3(devR, devG, devB)
        val borderCoherence = (1f - (edgeDrift * 1.8f + borderDev * 2.0f)).coerceIn(0f, 1f)

        // Foreground saliency map with gentle border roll-off.
        val denomR = devR * 2.5f + 0.08f
        val denomG = devG * 2.5f + 0.08f
        val denomB = devB * 2.5f + 0.08f
        val sal = FloatArray(nw * nh)
        val wxArr = FloatArray(nw) { x ->
            val u = (x.toFloat() / max(1, nw - 1) - 0.5f) * 2f
            val u2 = u * u
            1f - 0.55f * u2 * u2
        }
        var salMax = 0f
        var salSum = 0.0
        var salSumSq = 0.0
        for (y in 0 until nh) {
            val v = (y.toFloat() / max(1, nh - 1) - 0.5f) * 2f
            val v2 = v * v
            val wy = 1f - 0.55f * v2 * v2
            val rowOff = y * nw
            for (x in 0 until nw) {
                val pOff = (rowOff + x) * 3
                val dr = (rgbSmooth[pOff] - bgR) / denomR
                val dg = (rgbSmooth[pOff + 1] - bgG) / denomG
                val db = (rgbSmooth[pOff + 2] - bgB) / denomB
                val s = sqrt(dr * dr + dg * dg + db * db) * wxArr[x] * wy
                sal[rowOff + x] = s
                if (s > salMax) salMax = s
                salSum += s.toDouble()
                salSumSq += s.toDouble() * s.toDouble()
            }
        }
        val nPix = (nw * nh).toDouble()
        val salMean = (salSum / nPix).toFloat()
        val salVar = max(0.0, salSumSq / nPix - (salSum / nPix) * (salSum / nPix))
        val salStd = sqrt(salVar).toFloat()

        var fgConfidence = 0f
        var roi: FloatArray? = null
        var roiBounds: FloatArray? = null

        if (salMax > 0.25f) {
            val thr = max(salMean + 1.15f * salStd, salMax * 0.34f)
            var minX = nw
            var maxX = -1
            var minY = nh
            var maxY = -1
            var count = 0
            for (y in 0 until nh) {
                val rowOff = y * nw
                for (x in 0 until nw) {
                    if (sal[rowOff + x] >= thr) {
                        count++
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (count >= 12) {
                val x0 = max(0, minX - 2)
                val x1 = min(nw, maxX + 3)
                val y0 = max(0, minY - 2)
                val y1 = min(nh, maxY + 3)
                val bw = x1 - x0
                val bh = y1 - y0
                val areaFrac = (bw * bh).toFloat() / (nw * nh).toFloat()
                if (bw >= 8 && bh >= 8 && areaFrac < 0.90f) {
                    val locScore = ((0.90f - areaFrac) / 0.35f).coerceIn(0f, 1f)
                    val peakScore = ((salMax - 0.4f) / 2.5f).coerceIn(0f, 1f)
                    fgConfidence = (
                        borderCoherence *
                            (0.4f + 0.6f * locScore) *
                            (0.4f + 0.6f * peakScore)
                        ).coerceIn(0f, 1f)

                    val side = max(bw, bh).toFloat() * 1.15f
                    val cx = (x0 + x1) * 0.5f
                    val cy = (y0 + y1) * 0.5f
                    roiBounds = floatArrayOf(
                        ((cx - side * 0.5f) / nw).coerceIn(0f, 1f),
                        ((cy - side * 0.5f) / nh).coerceIn(0f, 1f),
                        ((cx + side * 0.5f) / nw).coerceIn(0f, 1f),
                        ((cy + side * 0.5f) / nh).coerceIn(0f, 1f),
                    )
                    roi = resampleSquareRoi(
                        rgb = rgb,
                        srcW = nw,
                        srcH = nh,
                        cx = cx,
                        cy = cy,
                        side = side,
                        outSize = OUT_SIZE,
                        bgR = bgR,
                        bgG = bgG,
                        bgB = bgB,
                    )
                }
            }
        }

        val finalRoi = roi ?: letterboxRgb(rgb, nw, nh, OUT_SIZE, bgR, bgG, bgB)
        val roiSmooth = boxBlur3x3(finalRoi, OUT_SIZE, OUT_SIZE)
        val descriptor = computeCanonicalHog(roiSmooth, OUT_SIZE)
        val texture = TextureDescriptor.extractFromRoi(roiSmooth, OUT_SIZE)
        return ShapeFeature(
            vector = descriptor,
            foregroundConfidence = fgConfidence,
            textureVector = texture,
            roiBounds = roiBounds,
            featureVersion = FEATURE_VERSION,
        )
    }

    private fun computeCanonicalHog(rgb: FloatArray, size: Int): FloatArray {
        val gh = size - 2
        val gw = size - 2
        val gxArr = FloatArray(gh * gw)
        val gyArr = FloatArray(gh * gw)
        val magArr = FloatArray(gh * gw)

        var magMax = 0f
        var magSum = 0.0
        var magSumSq = 0.0

        for (y in 0 until gh) {
            val r0 = y * size
            val r1 = (y + 1) * size
            val r2 = (y + 2) * size
            val outRow = y * gw
            for (x in 0 until gw) {
                val tl = (r0 + x) * 3
                val tc = (r0 + x + 1) * 3
                val tr = (r0 + x + 2) * 3
                val ml = (r1 + x) * 3
                val mr = (r1 + x + 2) * 3
                val bl = (r2 + x) * 3
                val bc = (r2 + x + 1) * 3
                val br = (r2 + x + 2) * 3

                var bestMag2 = -1f
                var bestGx = 0f
                var bestGy = 0f
                for (c in 0 until 3) {
                    val gx = -rgb[tl + c] + rgb[tr + c] -
                        2f * rgb[ml + c] + 2f * rgb[mr + c] -
                        rgb[bl + c] + rgb[br + c]
                    val gy = -rgb[tl + c] - 2f * rgb[tc + c] - rgb[tr + c] +
                        rgb[bl + c] + 2f * rgb[bc + c] + rgb[br + c]
                    val m2 = gx * gx + gy * gy
                    if (m2 > bestMag2) {
                        bestMag2 = m2
                        bestGx = gx
                        bestGy = gy
                    }
                }
                val mag = sqrt(max(0f, bestMag2))
                val idx = outRow + x
                gxArr[idx] = bestGx
                gyArr[idx] = bestGy
                magArr[idx] = mag
                if (mag > magMax) magMax = mag
                magSum += mag.toDouble()
                magSumSq += mag.toDouble() * mag.toDouble()
            }
        }

        val n = (gh * gw).toDouble()
        val magMean = (magSum / n).toFloat()
        val magStd = sqrt(max(0.0, magSumSq / n - (magSum / n) * (magSum / n))).toFloat()
        val thr = max(magMean + 0.55f * magStd, magMax * 0.16f)

        val desc = FloatArray(DIM)
        val cellH = gh.toFloat() / CELLS.toFloat()
        val cellW = gw.toFloat() / CELLS.toFloat()
        val piF = PI.toFloat()

        for (y in 0 until gh) {
            val cy = min(CELLS - 1, (y / cellH).toInt())
            val rowOff = y * gw
            for (x in 0 until gw) {
                val idx = rowOff + x
                val wMag = magArr[idx] - thr
                if (wMag <= 1e-6f) continue
                val cx = min(CELLS - 1, (x / cellW).toInt())
                var ang = atan2(gyArr[idx].toDouble(), gxArr[idx].toDouble()).toFloat()
                if (ang < 0f) ang += piF
                val binF = (ang / piF) * BINS.toFloat()
                val b0 = floor(binF).toInt().mod(BINS)
                val b1 = (b0 + 1) % BINS
                val f1 = binF - floor(binF)
                val base = (cy * CELLS + cx) * BINS
                desc[base + b0] += wMag * (1f - f1)
                desc[base + b1] += wMag * f1
            }
        }
        return VectorMath.normalize(desc)
    }

    private fun argbToRgbFloat(argb: IntArray, width: Int, height: Int): FloatArray {
        val out = FloatArray(width * height * 3)
        val total = width * height
        for (i in 0 until total) {
            val px = argb[i]
            val a = (px ushr 24) and 0xFF
            var r = (px ushr 16) and 0xFF
            var g = (px ushr 8) and 0xFF
            var b = px and 0xFF
            if (a < 255) {
                val invA = 255 - a
                r = (r * a + 255 * invA) / 255
                g = (g * a + 255 * invA) / 255
                b = (b * a + 255 * invA) / 255
            }
            val off = i * 3
            out[off] = r / 255f
            out[off + 1] = g / 255f
            out[off + 2] = b / 255f
        }
        return out
    }

    private fun bilinearResizeRgb(
        src: FloatArray,
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
    ): FloatArray {
        val out = FloatArray(dstW * dstH * 3)
        val scaleX = srcW.toFloat() / dstW.toFloat()
        val scaleY = srcH.toFloat() / dstH.toFloat()
        for (y in 0 until dstH) {
            val sy = ((y + 0.5f) * scaleY - 0.5f).coerceIn(0f, (srcH - 1).toFloat())
            val y0 = floor(sy).toInt().coerceIn(0, srcH - 1)
            val y1 = min(srcH - 1, y0 + 1)
            val fy = sy - y0
            val wy0 = 1f - fy
            for (x in 0 until dstW) {
                val sx = ((x + 0.5f) * scaleX - 0.5f).coerceIn(0f, (srcW - 1).toFloat())
                val x0 = floor(sx).toInt().coerceIn(0, srcW - 1)
                val x1 = min(srcW - 1, x0 + 1)
                val fx = sx - x0
                val wx0 = 1f - fx

                val o00 = (y0 * srcW + x0) * 3
                val o01 = (y0 * srcW + x1) * 3
                val o10 = (y1 * srcW + x0) * 3
                val o11 = (y1 * srcW + x1) * 3
                val dst = (y * dstW + x) * 3
                for (c in 0 until 3) {
                    out[dst + c] =
                        src[o00 + c] * wx0 * wy0 +
                            src[o01 + c] * fx * wy0 +
                            src[o10 + c] * wx0 * fy +
                            src[o11 + c] * fx * fy
                }
            }
        }
        return out
    }

    private fun resampleSquareRoi(
        rgb: FloatArray,
        srcW: Int,
        srcH: Int,
        cx: Float,
        cy: Float,
        side: Float,
        outSize: Int,
        bgR: Float,
        bgG: Float,
        bgB: Float,
    ): FloatArray {
        val out = FloatArray(outSize * outSize * 3)
        val step = if (outSize > 1) side / (outSize - 1).toFloat() else 0f
        val startX = cx - side * 0.5f
        val startY = cy - side * 0.5f
        for (y in 0 until outSize) {
            val gy = startY + y * step
            val iy = floor(gy).toInt()
            val fy = gy - iy
            val wy0 = 1f - fy
            val validY = iy in 0 until (srcH - 1)
            for (x in 0 until outSize) {
                val dst = (y * outSize + x) * 3
                val gx = startX + x * step
                val ix = floor(gx).toInt()
                if (!validY || ix !in 0 until (srcW - 1)) {
                    out[dst] = bgR
                    out[dst + 1] = bgG
                    out[dst + 2] = bgB
                } else {
                    val fx = gx - ix
                    val wx0 = 1f - fx
                    val o00 = (iy * srcW + ix) * 3
                    val o01 = (iy * srcW + ix + 1) * 3
                    val o10 = ((iy + 1) * srcW + ix) * 3
                    val o11 = ((iy + 1) * srcW + ix + 1) * 3
                    for (c in 0 until 3) {
                        out[dst + c] =
                            rgb[o00 + c] * wx0 * wy0 +
                                rgb[o01 + c] * fx * wy0 +
                                rgb[o10 + c] * wx0 * fy +
                                rgb[o11 + c] * fx * fy
                    }
                }
            }
        }
        return out
    }

    private fun letterboxRgb(
        rgb: FloatArray,
        srcW: Int,
        srcH: Int,
        outSize: Int,
        bgR: Float,
        bgG: Float,
        bgB: Float,
    ): FloatArray {
        val scale = outSize.toFloat() / max(srcW, srcH).toFloat()
        val nw = max(1, (srcW * scale).roundToInt())
        val nh = max(1, (srcH * scale).roundToInt())
        val resized = if (nw == srcW && nh == srcH) rgb else bilinearResizeRgb(rgb, srcW, srcH, nw, nh)
        val out = FloatArray(outSize * outSize * 3)
        for (i in 0 until outSize * outSize) {
            val off = i * 3
            out[off] = bgR
            out[off + 1] = bgG
            out[off + 2] = bgB
        }
        val ox = (outSize - nw) / 2
        val oy = (outSize - nh) / 2
        for (y in 0 until nh) {
            val srcRow = y * nw * 3
            val dstRow = ((oy + y) * outSize + ox) * 3
            System.arraycopy(resized, srcRow, out, dstRow, nw * 3)
        }
        return out
    }

    /** Fast separable 3x3 Gaussian approximation (`[1, 2, 1] / 4`) with edge replication. */
    private fun boxBlur3x3(src: FloatArray, w: Int, h: Int): FloatArray {
        val tmp = FloatArray(w * h * 3)
        val out = FloatArray(w * h * 3)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val xl = max(0, x - 1)
                val xr = min(w - 1, x + 1)
                val ol = (row + xl) * 3
                val oc = (row + x) * 3
                val orr = (row + xr) * 3
                for (c in 0 until 3) {
                    tmp[oc + c] = 0.25f * src[ol + c] + 0.5f * src[oc + c] + 0.25f * src[orr + c]
                }
            }
        }
        for (y in 0 until h) {
            val yt = max(0, y - 1) * w
            val yc = y * w
            val yb = min(h - 1, y + 1) * w
            for (x in 0 until w) {
                val ot = (yt + x) * 3
                val oc = (yc + x) * 3
                val ob = (yb + x) * 3
                for (c in 0 until 3) {
                    out[oc + c] = 0.25f * tmp[ot + c] + 0.5f * tmp[oc + c] + 0.25f * tmp[ob + c]
                }
            }
        }
        return out
    }

    private fun norm3(a: Float, b: Float, c: Float): Float = sqrt(a * a + b * b + c * c)
}
