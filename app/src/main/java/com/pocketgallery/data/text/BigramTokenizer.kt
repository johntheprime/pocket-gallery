package com.pocketgallery.data.text

/**
 * CJK bigram tokenizer for the FTS search index (schema v1, used by the
 * phase-5 search UI).
 *
 * Vanilla FTS tokenizers can't segment Chinese, so we tokenize ourselves:
 * - runs of CJK characters are emitted as overlapping bigrams (an unpaired
 *   single CJK char is kept as a unigram so 1-char searches still hit);
 * - runs of ASCII word characters are kept whole (so "IMG_2022" searches
 *   work on filenames);
 * - everything else is a separator.
 *
 * [segmentForIndex] output is stored in the FTS content column; queries must
 * run through the same segmentation ([segmentForQuery]).
 */
object BigramTokenizer {

    private fun isCjk(cp: Int): Boolean =
        cp in 0x3400..0x4DBF || // CJK ext A
            cp in 0x4E00..0x9FFF || // CJK unified
            cp in 0xF900..0xFAFF || // CJK compat ideographs
            cp in 0x3040..0x30FF || // hiragana + katakana
            cp in 0xAC00..0xD7AF // hangul

    private fun isAsciiWord(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9'

    private fun isTokenChar(c: Char): Boolean = isAsciiWord(c) || isCjk(c.code)

    fun tokens(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<String>()
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            when {
                isCjk(c.code) -> {
                    val start = i
                    while (i < n && isCjk(text[i].code)) i++
                    emitCjk(out, text, start, i)
                }
                isAsciiWord(c) -> {
                    val start = i
                    while (i < n && isAsciiWord(text[i])) i++
                    out.add(text.substring(start, i).lowercase())
                }
                else -> i++
            }
        }
        return out
    }

    private fun emitCjk(out: MutableList<String>, text: String, start: Int, end: Int) {
        val run = text.substring(start, end)
        if (run.length == 1) {
            out.add(run)
            return
        }
        for (j in 0 until run.length - 1) out.add(run.substring(j, j + 2))
    }

    /** Space-joined tokens for storing into the FTS content column. */
    fun segmentForIndex(text: String): String = tokens(text).joinToString(" ")

    /** Same segmentation for user queries; blank input → no-op MATCH string. */
    fun segmentForQuery(text: String): String = segmentForIndex(text)
}
