package com.pocketgallery.data.search

/**
 * Matches a text query against the detector's class labels (whole word /
 * phrase, case-insensitive). Labels come from the imported model's
 * `labels.txt`; a query like "dog on grass" matches the label "dog" while
 * "card" does not match "car". When a longer label matches, shorter labels
 * fully covered by its occurrence (e.g. "dog" inside "hot dog") are not
 * reported separately. Pure and unit-tested.
 */
object ObjectQueryMatcher {

    fun matchingLabels(query: String, labels: Collection<String>): List<String> {
        val text = query.trim().lowercase()
        if (text.isEmpty()) return emptyList()
        val candidates = labels
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }
        val covered = ArrayList<IntRange>()
        val matched = ArrayList<String>()
        for (label in candidates) {
            val pattern = Regex("(?<![a-z0-9])" + Regex.escape(label) + "(?![a-z0-9])")
            val ranges = pattern.findAll(text).map { it.range }.toList()
            if (ranges.isEmpty()) continue
            val uncovered = ranges.any { range -> covered.none { it.containsRange(range) } }
            if (!uncovered) continue
            matched.add(label)
            covered.addAll(ranges)
        }
        return matched.sorted()
    }

    private fun IntRange.containsRange(other: IntRange): Boolean =
        first <= other.first && last >= other.last
}
