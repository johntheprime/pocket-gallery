package com.pocketgallery.data.ocr

import com.pocketgallery.data.text.BigramTokenizer

/**
 * Reverse lookup for search results: which OCR line(s) actually contain the
 * matched text? Positions (not photo line indices) are returned so callers map
 * them to whatever indexing they use.
 *
 * A line matches when it contains any of the query's tokens — ASCII words
 * case-insensitively, CJK terms/bigrams as literal substrings (bigrams are
 * contiguous substrings of real text, so containment is exact).
 */
object OcrHighlight {

    fun matchedPositions(lineTexts: List<String>, query: String?): Set<Int> {
        val tokens = tokenize(query) ?: return emptySet()
        val result = mutableSetOf<Int>()
        for ((i, line) in lineTexts.withIndex()) {
            val lower = line.lowercase()
            if (tokens.any { lower.contains(it) }) result.add(i)
        }
        return result
    }

    /** Lowercased ASCII words + CJK unigrams/bigrams of the query. */
    private fun tokenize(query: String?): List<String>? {
        if (query.isNullOrBlank()) return null
        return BigramTokenizer.segmentForQuery(query)
            .split(' ')
            .filter { it.isNotBlank() }
            .map { it.lowercase() }
            .takeIf { it.isNotEmpty() }
    }
}
