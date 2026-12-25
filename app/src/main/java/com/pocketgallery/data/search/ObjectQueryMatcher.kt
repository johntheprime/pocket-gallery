package com.pocketgallery.data.search

import java.util.Locale

/**
 * Matches a text query against the detector's class labels (whole word /
 * phrase, case-insensitive) and the offline multilingual aliases in
 * [ObjectLabelAliases]. Labels come from the imported model's `labels.txt`; a
 * query like "dog on grass" matches the label "dog" while "card" does not
 * match "car". Chinese queries such as "热狗" or "汽車" and English synonyms
 * such as "sofa" or "bike" match their COCO class labels while returning the
 * original stored label for the database lookup. When a longer term matches,
 * shorter terms fully covered by its occurrence (e.g. "dog" inside "hot dog")
 * are not reported separately. Pure and unit-tested.
 */
object ObjectQueryMatcher {

    private data class Candidate(val term: String, val label: String)

    fun matchingLabels(query: String, labels: Collection<String>): List<String> {
        val text = query.trim().lowercase(Locale.ROOT)
        if (text.isEmpty()) return emptyList()
        val candidates = ArrayList<Candidate>()
        for (label in labels) {
            if (label.isBlank()) continue
            val seenTerms = HashSet<String>()
            for (rawTerm in ObjectLabelAliases.termsFor(label) + label) {
                val term = rawTerm.trim().lowercase(Locale.ROOT)
                if (term.isNotEmpty() && seenTerms.add(term)) {
                    candidates.add(Candidate(term, label))
                }
            }
        }
        val ordered = candidates.sortedByDescending { it.term.length }
        val covered = ArrayList<IntRange>()
        val matched = LinkedHashSet<String>()
        for (candidate in ordered) {
            val pattern = Regex("(?<![a-z0-9])" + Regex.escape(candidate.term) + "(?![a-z0-9])")
            val ranges = pattern.findAll(text).map { it.range }.toList()
            if (ranges.isEmpty()) continue
            val uncovered = ranges.any { range -> covered.none { it.containsRange(range) } }
            if (!uncovered) continue
            matched.add(candidate.label)
            covered.addAll(ranges)
        }
        return matched.sorted()
    }

    private fun IntRange.containsRange(other: IntRange): Boolean =
        first <= other.first && last >= other.last
}
