package com.pocketgallery.data.ocr

/**
 * Pure comparison of two OCR line lists: baseline is the currently saved OCR
 * result, candidate is a preview from another engine run. Never mutates data.
 */
object OcrComparison {

    enum class LineStatus { UNCHANGED, MODIFIED, ADDED }

    data class Result(
        /** One status per candidate line, in candidate order. */
        val statuses: List<LineStatus>,
        val unchangedCount: Int,
        val modifiedCount: Int,
        val addedCount: Int,
        /** Baseline lines (original text, original order) with no counterpart. */
        val missingLines: List<String>,
        /** 0..100 character-level Dice LCS similarity of the full texts. */
        val similarityPercent: Int,
        val candidateCharCount: Int,
        val baselineCharCount: Int,
    ) {
        val hasDifferences: Boolean
            get() = modifiedCount > 0 || addedCount > 0 || missingLines.isNotEmpty()
    }

    private const val MAX_SIM_CHARS = 4000
    private const val MAX_LINE_LCS_CELLS = 4_000_000L

    fun compare(baselineLines: List<String>, candidateLines: List<String>): Result {
        val baseNorm = baselineLines.map { it.trim() }
        val candNorm = candidateLines.map { it.trim() }
        val statuses = MutableList(candidateLines.size) { LineStatus.UNCHANGED }
        val missing = mutableListOf<String>()

        val anchors = lcsAnchors(baseNorm, candNorm) + (baseNorm.size to candNorm.size)
        var bFrom = 0
        var cFrom = 0
        for ((anchorB, anchorC) in anchors) {
            val gapB = bFrom until anchorB
            val gapC = cFrom until anchorC
            val paired = minOf(gapB.count(), gapC.count())
            for (k in 0 until paired) {
                statuses[gapC.elementAt(k)] = LineStatus.MODIFIED
            }
            for (k in paired until gapC.count()) {
                statuses[gapC.elementAt(k)] = LineStatus.ADDED
            }
            for (k in paired until gapB.count()) {
                missing.add(baselineLines[gapB.elementAt(k)])
            }
            if (anchorB < baseNorm.size && anchorC < candNorm.size) {
                statuses[anchorC] = LineStatus.UNCHANGED
            }
            bFrom = anchorB + 1
            cFrom = anchorC + 1
        }

        val baselineText = baselineLines.joinToString("\n")
        val candidateText = candidateLines.joinToString("\n")
        return Result(
            statuses = statuses,
            unchangedCount = statuses.count { it == LineStatus.UNCHANGED },
            modifiedCount = statuses.count { it == LineStatus.MODIFIED },
            addedCount = statuses.count { it == LineStatus.ADDED },
            missingLines = missing,
            similarityPercent = charSimilarityPercent(baselineText, candidateText),
            candidateCharCount = candidateLines.sumOf { it.length },
            baselineCharCount = baselineLines.sumOf { it.length },
        )
    }

    /**
     * Exact-match line LCS pairs, skipping blank trimmed lines so whitespace
     * never anchors an alignment.
     */
    internal fun lcsAnchors(base: List<String>, cand: List<String>): List<Pair<Int, Int>> {
        val n = base.size
        val m = cand.size
        if (n == 0 || m == 0) return emptyList()
        if (n.toLong() * m.toLong() > MAX_LINE_LCS_CELLS) {
            // Bounded fallback for pathological line counts: pair by position.
            val limit = minOf(n, m)
            return (0 until limit).filter { base[it].isNotEmpty() && base[it] == cand[it] }
                .map { it to it }
        }
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (base[i].isNotEmpty() && base[i] == cand[j]) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }
        val pairs = ArrayList<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                base[i].isNotEmpty() && base[i] == cand[j] -> {
                    pairs.add(i to j)
                    i++
                    j++
                }
                dp[i + 1][j] >= dp[i][j + 1] -> i++
                else -> j++
            }
        }
        return pairs
    }

    internal fun charSimilarityPercent(baseline: String, candidate: String): Int {
        val a = baseline.take(MAX_SIM_CHARS)
        val b = candidate.take(MAX_SIM_CHARS)
        if (a.isEmpty() && b.isEmpty()) return 100
        if (a.isEmpty() || b.isEmpty()) return 0
        var prev = IntArray(b.length + 1)
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                curr[j] = if (a[i - 1] == b[j - 1]) {
                    prev[j - 1] + 1
                } else {
                    maxOf(prev[j], curr[j - 1])
                }
            }
            val tmp = prev
            prev = curr
            curr = tmp
            curr.fill(0)
        }
        val lcs = prev[b.length]
        return (200.0 * lcs / (a.length + b.length)).toInt().coerceIn(0, 100)
    }
}
