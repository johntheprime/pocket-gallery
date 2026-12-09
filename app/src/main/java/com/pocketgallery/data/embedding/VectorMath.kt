package com.pocketgallery.data.embedding

import kotlin.math.sqrt

/**
 * Pure vector math for the offline embedding index (CLIP image/text vectors).
 *
 * Vectors are L2-normalized at index time, so similarity is a dot product.
 * All functions are framework-free and unit-tested.
 */
object VectorMath {

    fun dot(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) { "Vector dim mismatch: ${a.size} vs ${b.size}" }
        var sum = 0f
        for (i in a.indices) {
            sum += a[i] * b[i]
        }
        return sum
    }

    fun l2Norm(a: FloatArray): Float {
        var sum = 0f
        for (v in a) {
            sum += v * v
        }
        return sqrt(sum)
    }

    /** Returns a new unit-length vector. A zero vector stays zero. */
    fun normalize(a: FloatArray): FloatArray {
        val norm = l2Norm(a)
        if (norm == 0f) return a.copyOf()
        val out = FloatArray(a.size)
        for (i in a.indices) {
            out[i] = a[i] / norm
        }
        return out
    }

    /** Cosine similarity. Safe for non-normalized inputs; returns 0 for zero vectors. */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) { "Vector dim mismatch: ${a.size} vs ${b.size}" }
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            val av = a[i]
            val bv = b[i]
            dot += av * bv
            normA += av * av
            normB += bv * bv
        }
        if (normA == 0f || normB == 0f) return 0f
        return dot / (sqrt(normA) * sqrt(normB))
    }

    data class ScoredId(val id: Long, val score: Float)

    data class ScoredPhoto(val photoId: Long, val score: Float)

    /**
     * Top-[k] ids by dot-product score against [query]. [query] and all vectors
     * must be the same dimension; when vectors are pre-normalized this equals
     * cosine similarity. Results are sorted by score desc, then id asc for
     * stability. Scores below [minScore] are excluded.
     */
    fun topK(
        query: FloatArray,
        ids: LongArray,
        vectors: Array<FloatArray>,
        k: Int,
        minScore: Float = Float.NEGATIVE_INFINITY,
    ): List<ScoredId> {
        require(ids.size == vectors.size) {
            "ids/vectors size mismatch: ${ids.size} vs ${vectors.size}"
        }
        if (k <= 0 || ids.isEmpty()) return emptyList()
        // Small k (default use is ~20-50) — keep a simple bounded list.
        val best = ArrayList<ScoredId>(minOf(k, ids.size))
        for (i in ids.indices) {
            val score = dot(query, vectors[i])
            if (!score.isFinite() || score < minScore) continue
            insertTopK(best, ScoredId(ids[i], score), k)
        }
        return best
    }

    private fun insertTopK(best: MutableList<ScoredId>, candidate: ScoredId, k: Int) {
        val pos = best.indexOfFirst { compareScores(candidate, it) < 0 }
        val insertAt = if (pos == -1) best.size else pos
        if (insertAt >= k) return
        best.add(insertAt, candidate)
        if (best.size > k) best.removeAt(best.lastIndex)
    }

    // score desc, id asc
    private fun compareScores(a: ScoredId, b: ScoredId): Int {
        val byScore = b.score.compareTo(a.score)
        return if (byScore != 0) byScore else a.id.compareTo(b.id)
    }

    /**
     * Encode float32 vector to little-endian float16 bytes (2 bytes per value).
     * Used for compact on-disk embedding storage.
     */
    fun encodeFloat16(values: FloatArray): ByteArray {
        val out = ByteArray(values.size * 2)
        for (i in values.indices) {
            val bits = floatToFloat16Bits(values[i])
            out[i * 2] = (bits and 0xFF).toByte()
            out[i * 2 + 1] = ((bits ushr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Decode little-endian float16 bytes to float32 vector. */
    fun decodeFloat16(bytes: ByteArray): FloatArray {
        require(bytes.size % 2 == 0) { "Float16 byte length must be even: ${bytes.size}" }
        val out = FloatArray(bytes.size / 2)
        for (i in out.indices) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt() and 0xFF
            out[i] = float16BitsToFloat((hi shl 8) or lo)
        }
        return out
    }

    // IEEE 754 binary16 conversion (round-to-nearest-even).
    internal fun floatToFloat16Bits(value: Float): Int {
        val bits = value.toRawBits()
        val sign = (bits ushr 16) and 0x8000
        val abs = bits and 0x7fffffff
        if (abs >= 0x7f800000) {
            // Inf/NaN
            val mant = if (abs > 0x7f800000) 0x200 else 0 // NaN -> qNaN, Inf -> 0
            return sign or 0x7c00 or mant
        }
        if (abs > 0x477fefff) return sign or 0x7c00 // overflow -> Inf
        if (abs < 0x38800000) {
            // subnormal or zero
            if (abs < 0x33000001) return sign // too small -> signed zero
            val mant = (abs and 0x7fffff) or 0x800000
            val shift = 113 - (abs ushr 23)
            val halfMant = mant ushr shift
            val round = (mant ushr (shift - 1)) and 1
            val lost = mant and ((1 shl (shift - 1)) - 1)
            return sign or (halfMant + if (round == 1 && (lost != 0 || (halfMant and 1) == 1)) 1 else 0)
        }
        val halfExp = ((abs ushr 23) - 127 + 15) shl 10
        val halfMant = (abs ushr 13) and 0x3ff
        val roundBit = (abs ushr 12) and 1
        val lost = abs and 0xfff
        val rounded = halfMant + if (roundBit == 1 && (lost != 0 || (halfMant and 1) == 1)) 1 else 0
        return if (rounded == 0x400) sign or (halfExp + 0x400) else sign or halfExp or rounded
    }

    internal fun float16BitsToFloat(bits: Int): Float {
        val sign = (bits and 0x8000) shl 16
        val exp = (bits ushr 10) and 0x1f
        val mant = bits and 0x3ff
        val result = when (exp) {
            0 -> {
                if (mant == 0) {
                    sign
                } else {
                    // subnormal
                    var m = mant
                    var e = -14
                    while ((m and 0x400) == 0) {
                        m = m shl 1
                        e -= 1
                    }
                    m = m and 0x3ff
                    sign or ((e + 127) shl 23) or (m shl 13)
                }
            }
            31 -> sign or 0x7f800000 or (mant shl 13) // Inf/NaN
            else -> sign or ((exp - 15 + 127) shl 23) or (mant shl 13)
        }
        return Float.fromBits(result)
    }
}
