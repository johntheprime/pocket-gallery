package com.pocketgallery.data.embedding

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Query-time rotation tolerance for the canonical foreground descriptors
 * ([ShapeDescriptor] `canonical-hog-v1` and [TextureDescriptor] `roi-color-hsv-v1`).
 *
 * The stored descriptors are tied to absolute image axes: a 4x4 spatial grid x
 * 8 unsigned gradient-orientation bins for shape, and a 2x2 spatial grid x 11
 * HSV bins for texture. Rotating the photographed object by 90 degrees both
 * permutes the spatial cells and shifts the orientation bins by 4, so the raw
 * cosine drops sharply (e.g. 1.00 -> 0.33 on synthetic eyewear) even though
 * MobileCLIP's global score stays high (~0.81).
 *
 * This matcher rotates the *query* descriptor across a fixed set of in-plane
 * angles and takes the best cosine against each candidate descriptor. It is
 * pure query-side math over already-stored sidecars: no extra ONNX inference,
 * no schema change, no index rebuild, and no extra storage. The 0-degree
 * variant is included verbatim, so upright matches are never scored lower than
 * the previous single-orientation comparison.
 *
 * Scope: exact for quarter turns (90/180/270 degrees) and interpolated for
 * arbitrary in-plane tilts. Out-of-plane 3D perspective changes are not
 * geometric rotations and are not covered (see
 * `docs/reference/SIMILARITY-ACCURACY-BENCHMARK.md` §5.3).
 */
object RotationTolerantMatcher {

    /** Sweep covers quarter turns exactly and 15-degree steps in between. */
    val ANGLES_DEG: FloatArray = floatArrayOf(
        -90f, -75f, -60f, -45f, -30f, -15f,
        0f,
        15f, 30f, 45f, 60f, 75f, 90f,
        180f,
    )

    /** Index of the upright (0-degree) variant in [ANGLES_DEG]. */
    const val UPRIGHT_INDEX = 6

    data class BestMatch(
        val score: Float,
        val angleDeg: Float,
        val angleIndex: Int,
    )

    data class BestPair(
        val shapeScore: Float,
        val textureScore: Float?,
        val angleDeg: Float,
        val angleIndex: Int,
    )

    /**
     * Rotates a [cells]x[cells]x[bins] unsigned-orientation histogram by
     * [angleDeg] degrees. Spatial cells are rotated around the ROI center using
     * bilinear splatting; orientation bins shift cyclically by
     * `angleDeg / 180 * bins` because unsigned gradients live in `[0, pi)`.
     * Quarter turns take an exact integer permutation path.
     */
    fun rotateHog(
        desc: FloatArray,
        angleDeg: Float,
        cells: Int = ShapeDescriptor.CELLS,
        bins: Int = ShapeDescriptor.BINS,
    ): FloatArray {
        val expected = cells * cells * bins
        require(desc.size == expected) { "HOG size ${desc.size} != $expected" }
        if (angleDeg % 360f == 0f) return desc.copyOf()

        val shifted = shiftBins(desc, cells, bins, angleDeg / 180f * bins)
        val rotated = rotateSpatial(shifted, cells, bins, angleDeg)
        return VectorMath.normalize(rotated)
    }

    /**
     * Rotates a [cells]x[cells]x[groupBins] orientation-independent histogram
     * (the HSV texture descriptor: 2x2x11) by [angleDeg] degrees.
     */
    fun rotateTexture(
        desc: FloatArray,
        angleDeg: Float,
        cells: Int = TextureDescriptor.CELLS,
        groupBins: Int = TextureDescriptor.BIN_GROUPS,
    ): FloatArray {
        val expected = cells * cells * groupBins
        require(desc.size == expected) { "Texture size ${desc.size} != $expected" }
        if (angleDeg % 360f == 0f) return desc.copyOf()

        val rotated = rotateSpatial(desc, cells, groupBins, angleDeg)
        return VectorMath.normalize(rotated)
    }

    /** Precomputes one normalized rotated copy of [hog] per [ANGLES_DEG] entry. */
    fun hogVariants(hog: FloatArray): Array<FloatArray> =
        ANGLES_DEG.map { rotateHog(hog, it) }.toTypedArray()

    /** Precomputes one normalized rotated copy of [texture] per [ANGLES_DEG] entry. */
    fun textureVariants(texture: FloatArray): Array<FloatArray> =
        ANGLES_DEG.map { rotateTexture(texture, it) }.toTypedArray()

    /**
     * Best cosine of [candidate] against any rotated query variant. Always
     * >= the upright cosine because [UPRIGHT_INDEX] is part of the sweep.
     */
    fun bestMatch(variants: Array<FloatArray>, candidate: FloatArray): BestMatch {
        require(variants.size == ANGLES_DEG.size)
        var best = -1f
        var bestIdx = UPRIGHT_INDEX
        for (i in variants.indices) {
            val d = VectorMath.dot(variants[i], candidate)
            if (d.isFinite() && d > best) {
                best = d
                bestIdx = i
            }
        }
        return BestMatch(
            score = if (best < 0f) 0f else best.coerceIn(0f, 1f),
            angleDeg = ANGLES_DEG[bestIdx],
            angleIndex = bestIdx,
        )
    }

    /**
     * Picks the best angle from the shape sweep and reads both the shape and
     * texture cosines at that same angle, keeping the two channels spatially
     * consistent. Returns null texture when no texture variants are supplied.
     */
    fun bestPair(
        shapeVariants: Array<FloatArray>,
        textureVariants: Array<FloatArray>?,
        candidateShape: FloatArray,
        candidateTexture: FloatArray?,
    ): BestPair {
        val shape = bestMatch(shapeVariants, candidateShape)
        val texture = if (textureVariants != null && candidateTexture != null) {
            VectorMath.dot(textureVariants[shape.angleIndex], candidateTexture)
                .takeIf { it.isFinite() }
                ?.coerceIn(0f, 1f)
        } else {
            null
        }
        return BestPair(
            shapeScore = shape.score,
            textureScore = texture,
            angleDeg = shape.angleDeg,
            angleIndex = shape.angleIndex,
        )
    }

    /** Cyclic fractional shift of the orientation bins inside every spatial cell. */
    private fun shiftBins(
        desc: FloatArray,
        cells: Int,
        bins: Int,
        shift: Float,
    ): FloatArray {
        val out = FloatArray(desc.size)
        val exact = (shift / bins).roundToInt() * bins
        val integerShift = if (abs(shift - exact) < 1e-4f) {
            ((exact % bins) + bins) % bins
        } else {
            -1
        }
        for (cell in 0 until cells * cells) {
            val base = cell * bins
            if (integerShift >= 0) {
                for (b in 0 until bins) {
                    out[base + ((b + integerShift) % bins)] = desc[base + b]
                }
            } else {
                val wrapped = ((shift % bins) + bins) % bins
                for (b in 0 until bins) {
                    val t = b + wrapped
                    val lo = floor(t).toInt() % bins
                    val hi = (lo + 1) % bins
                    val f = t - floor(t)
                    out[base + lo] += desc[base + b] * (1f - f)
                    out[base + hi] += desc[base + b] * f
                }
            }
        }
        return out
    }

    /** Bilinear spatial-cell rotation around the descriptor center. */
    private fun rotateSpatial(
        desc: FloatArray,
        cells: Int,
        bins: Int,
        angleDeg: Float,
    ): FloatArray {
        val out = FloatArray(desc.size)
        val quarter = (angleDeg / 90f).roundToInt()
        if (abs(angleDeg - quarter * 90f) < 1e-4f) {
            val q = ((quarter % 4) + 4) % 4
            for (cy in 0 until cells) {
                for (cx in 0 until cells) {
                    val (nx, ny) = when (q) {
                        0 -> cx to cy
                        1 -> (cells - 1 - cy) to cx
                        2 -> (cells - 1 - cx) to (cells - 1 - cy)
                        else -> cy to (cells - 1 - cx)
                    }
                    val src = (cy * cells + cx) * bins
                    val dst = (ny * cells + nx) * bins
                    System.arraycopy(desc, src, out, dst, bins)
                }
            }
            return out
        }

        val rad = Math.toRadians(angleDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val half = cells * 0.5f
        for (cy in 0 until cells) {
            for (cx in 0 until cells) {
                val u = cx + 0.5f - half
                val v = cy + 0.5f - half
                val fx = c * u - s * v + half - 0.5f
                val fy = s * u + c * v + half - 0.5f
                val x0 = floor(fx).toInt()
                val y0 = floor(fy).toInt()
                val tx = fx - x0
                val ty = fy - y0
                val src = (cy * cells + cx) * bins
                for (dy in 0..1) {
                    val ny = y0 + dy
                    val wy = if (dy == 0) 1f - ty else ty
                    if (ny !in 0 until cells || wy <= 0f) continue
                    for (dx in 0..1) {
                        val nx = x0 + dx
                        val w = (if (dx == 0) 1f - tx else tx) * wy
                        if (nx !in 0 until cells || w <= 0f) continue
                        val dst = (ny * cells + nx) * bins
                        for (b in 0 until bins) {
                            out[dst + b] += desc[src + b] * w
                        }
                    }
                }
            }
        }
        return out
    }
}
