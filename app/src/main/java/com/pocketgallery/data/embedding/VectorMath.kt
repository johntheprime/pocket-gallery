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

    /**
     * True when [v] plausibly is a real CLIP embedding instead of a numeric
     * artifact: finite, non-zero, no single component dominating, and enough
     * components carrying signal.
     *
     * A single blown-up component (observed 48128 next to otherwise healthy
     * ~0.04 values) normalizes to a "one-hot" (max 1.0, everything else ~1e-6)
     * that matches every other broken vector at cosine ~1.0 and nothing else —
     * so broken rows cluster together and real matches disappear. The check is
     * scale-invariant so it also catches the artifact before normalization.
     */
    fun isSaneEmbedding(v: FloatArray): Boolean {
        if (v.size < MIN_SPREAD_SIZE) return false
        var sumSq = 0.0
        var maxAbs = 0f
        for (x in v) {
            if (!x.isFinite()) return false
            val a = if (x < 0f) -x else x
            if (a > maxAbs) maxAbs = a
            sumSq += a.toDouble() * a
        }
        if (maxAbs <= 0f) return false
        val norm = sqrt(sumSq)
        if (norm <= 0.0) return false
        if (maxAbs / norm > MAX_DOMINANCE) return false
        val cut = maxAbs * SPREAD_CUT_RATIO
        var spread = 0
        for (x in v) {
            val a = if (x < 0f) -x else x
            if (a >= cut) spread++
        }
        return spread >= minSpread(v.size)
    }

    /**
     * [isSaneEmbedding] plus the magnitude range the bundled vision model emits.
     * The vision graph ends in a plain projection (no normalization), so the raw
     * norm depends on the scene: measured ~0.66-1.15 for ordinary photos, 2.50
     * for an all-white 256x256 input (white UI screenshots land there) and 3.01
     * for all black. Storage or preprocessing bugs land far outside that range
     * (e.g. a double-normalized input at ~1e6), so the window only has to exclude
     * artifacts, not model a narrow band.
     */
    fun isUsableImageEmbedding(v: FloatArray): Boolean {
        if (!isSaneEmbedding(v)) return false
        val norm = l2Norm(v)
        return norm.isFinite() && norm in MIN_IMAGE_NORM..MAX_IMAGE_NORM
    }

    private fun minSpread(size: Int): Int = (size / SPREAD_DIVISOR).coerceAtLeast(4)

    private const val MIN_SPREAD_SIZE = 32

    /** No component may carry more than this fraction of the L2 norm. */
    private const val MAX_DOMINANCE = 0.8f

    /** A component counts toward "spread" when its magnitude is >= this * max. */
    private const val SPREAD_CUT_RATIO = 0.02f

    /** At least 1/16 of the dimensions must carry signal. */
    private const val SPREAD_DIVISOR = 16

    /**
     * Raw-norm window for image embeddings. Screenshots with white backgrounds
     * are legitimate at ~2.5 (the graph does not normalize), so the ceiling must
     * stay well clear of that; artifacts are orders of magnitude larger.
     */
    private const val MIN_IMAGE_NORM = 0.1f
    private const val MAX_IMAGE_NORM = 10f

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
        if (k > 64) {
            val collector = TopKCollector(minOf(k, ids.size))
            for (i in ids.indices) {
                val score = dot(query, vectors[i])
                if (!score.isFinite() || score < minScore) continue
                collector.offer(ids[i], score)
            }
            return collector.toSortedList()
        }
        val best = ArrayList<ScoredId>(minOf(k, ids.size))
        for (i in ids.indices) {
            val score = dot(query, vectors[i])
            if (!score.isFinite() || score < minScore) continue
            insertTopK(best, ScoredId(ids[i], score), k)
        }
        return best
    }

    /**
     * Top-[k] ids that satisfy every query vector: each condition's cosine
     * must clear [minScore]. Results are ranked by mean score descending (then
     * id ascending), so a photo matching all conditions more strongly comes
     * first. Used for comma-separated semantic search conditions.
     */
    fun topKAll(
        queries: List<FloatArray>,
        ids: LongArray,
        vectors: Array<FloatArray>,
        k: Int,
        minScore: Float = Float.NEGATIVE_INFINITY,
    ): List<ScoredId> {
        require(ids.size == vectors.size) {
            "ids/vectors size mismatch: ${ids.size} vs ${vectors.size}"
        }
        if (queries.isEmpty() || k <= 0 || ids.isEmpty()) return emptyList()
        val dim = queries.first().size
        require(queries.all { it.size == dim }) { "query vector dim mismatch" }
        val best = ArrayList<ScoredId>(minOf(k, ids.size))
        for (i in ids.indices) {
            val vector = vectors[i]
            require(vector.size == dim) { "vector dim mismatch: ${vector.size} vs $dim" }
            var sum = 0f
            var matchesAll = true
            for (query in queries) {
                val score = dot(query, vector)
                if (!score.isFinite() || score < minScore) {
                    matchesAll = false
                    break
                }
                sum += score
            }
            if (!matchesAll) continue
            insertTopK(best, ScoredId(ids[i], sum / queries.size), k)
        }
        return best
    }

    /**
     * Top-[k] ids for grouped queries: each condition group may hold several
     * alternative phrases (synonyms / prompt variants). Within a group a photo
     * keeps its best cosine (OR); every group must clear [minScore] (AND) and
     * results are ranked by the mean of the group best scores.
     */
    fun topKGrouped(
        groups: List<List<FloatArray>>,
        ids: LongArray,
        vectors: Array<FloatArray>,
        k: Int,
        minScore: Float = Float.NEGATIVE_INFINITY,
    ): List<ScoredId> {
        require(ids.size == vectors.size) {
            "ids/vectors size mismatch: ${ids.size} vs ${vectors.size}"
        }
        if (k <= 0 || ids.isEmpty() || groups.isEmpty() || groups.any { it.isEmpty() }) {
            return emptyList()
        }
        val dim = groups.first().first().size
        require(groups.all { group -> group.all { it.size == dim } }) {
            "query vector dim mismatch"
        }
        val best = ArrayList<ScoredId>(minOf(k, ids.size))
        for (i in ids.indices) {
            val vector = vectors[i]
            require(vector.size == dim) { "vector dim mismatch: ${vector.size} vs $dim" }
            var sum = 0f
            var matchesAll = true
            for (group in groups) {
                var groupBest = Float.NEGATIVE_INFINITY
                for (query in group) {
                    val score = dot(query, vector)
                    if (score.isFinite() && score > groupBest) groupBest = score
                }
                if (!groupBest.isFinite() || groupBest < minScore) {
                    matchesAll = false
                    break
                }
                sum += groupBest
            }
            if (!matchesAll) continue
            insertTopK(best, ScoredId(ids[i], sum / groups.size), k)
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
     * Bounded streaming top-K collector backed by a min-heap (O(N log K) time,
     * O(K) memory). Eliminates full-library FloatArray retention and O(N^2)
     * insertion when K is large. Tie-breaks match [topK]: score desc, id asc.
     */
    class TopKCollector(private val k: Int) {
        private val heap = java.util.PriorityQueue<ScoredId>(
            k.coerceIn(1, 4096),
            Comparator { a, b ->
                // Worst item at heap root: lower score first, larger id first.
                val byScore = a.score.compareTo(b.score)
                if (byScore != 0) byScore else b.id.compareTo(a.id)
            },
        )

        fun offer(id: Long, score: Float) {
            if (k <= 0 || !score.isFinite()) return
            if (heap.size < k) {
                heap.add(ScoredId(id, score))
                return
            }
            val worst = heap.peek() ?: return
            val better = score > worst.score || (score == worst.score && id < worst.id)
            if (better) {
                heap.poll()
                heap.add(ScoredId(id, score))
            }
        }

        fun toSortedList(): List<ScoredId> =
            heap.sortedWith { a, b ->
                val byScore = b.score.compareTo(a.score)
                if (byScore != 0) byScore else a.id.compareTo(b.id)
            }
    }

    /**
     * Safe float16 decode that never throws on malformed, truncated, or
     * dimension-mismatched rows. Returns null when the blob cannot produce a
     * valid finite vector of length [expectedDim].
     */
    /**
     * Zero-allocation float16 decode + optional usability check + in-place L2
     * normalization into caller-owned [dest]. Eliminates per-row `FloatArray`
     * churn when streaming tens of thousands of embeddings.
     */
    fun decodeNormalizedInto(
        bytes: ByteArray,
        dest: FloatArray,
        requireUsable: Boolean = true,
    ): Boolean {
        if (dest.isEmpty() || bytes.size != dest.size * 2) return false
        var sumSq = 0.0
        for (i in dest.indices) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt() and 0xFF
            val v = float16BitsToFloat((hi shl 8) or lo)
            if (!v.isFinite()) return false
            dest[i] = v
            sumSq += v.toDouble() * v.toDouble()
        }
        if (sumSq <= 1e-12) return false
        if (requireUsable && !isUsableImageEmbedding(dest)) return false
        val inv = (1.0 / sqrt(sumSq)).toFloat()
        if (!inv.isFinite()) return false
        for (i in dest.indices) dest[i] *= inv
        return true
    }

    fun decodeFloat16OrNull(bytes: ByteArray, expectedDim: Int): FloatArray? {
        if (expectedDim <= 0 || bytes.size != expectedDim * 2) return null
        val out = FloatArray(expectedDim)
        for (i in 0 until expectedDim) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt() and 0xFF
            val v = float16BitsToFloat((hi shl 8) or lo)
            if (!v.isFinite()) return null
            out[i] = v
        }
        return out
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
            // Subnormal half (|value| < 2^-14). The float32 significand is a
            // 24-bit integer scaled by 2^(exp-150); a half subnormal is
            // h * 2^-24, so h = significand shr (126 - exp). Using any other
            // constant (e.g. 113) shifts the result into the exponent field and
            // turns a tiny component into a huge bogus one (0.00001 -> 48128).
            if (abs < 0x33000001) return sign // too small -> signed zero
            val mant = (abs and 0x7fffff) or 0x800000
            val shift = 126 - (abs ushr 23)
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
