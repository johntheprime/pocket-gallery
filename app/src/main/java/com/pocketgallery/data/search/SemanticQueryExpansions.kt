package com.pocketgallery.data.search

import java.util.Locale

/**
 * Offline synonym expansion for the CLIP text tower. Ambiguous or generic
 * phrases are embedded together with more specific alternatives, and each
 * photo keeps its best cosine inside the group (see `VectorMath.topKGrouped`).
 * For example "glasses" is ambiguous between drinking glasses and eyeglasses,
 * so "eyeglasses" / "spectacles" are tried alongside it and a product photo of
 * eyeglasses scores clearly higher against the specific phrase.
 *
 * Kept intentionally small and explicit: every entry here is embedded on each
 * search for its phrase, and the bundled text tower is English-only.
 */
object SemanticQueryExpansions {

    private val EXTRA: Map<String, List<String>> = mapOf(
        "glasses" to listOf("eyeglasses", "spectacles"),
        "eyeglasses" to listOf("glasses", "spectacles"),
        "spectacles" to listOf("glasses", "eyeglasses"),
        "watch" to listOf("wristwatch"),
        "phone" to listOf("smartphone", "mobile phone"),
        "bike" to listOf("bicycle"),
        "sofa" to listOf("couch"),
        "fridge" to listOf("refrigerator"),
        "tv" to listOf("television"),
        "laptop" to listOf("notebook computer"),
    )

    /** Upper bound on variants embedded for one condition (base + extras). */
    const val MAX_VARIANTS = 4

    fun expand(text: String): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val key = trimmed.lowercase(Locale.ROOT)
        val extras = EXTRA[key].orEmpty()
        return (listOf(trimmed) + extras)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_VARIANTS)
    }
}
