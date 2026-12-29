package com.pocketgallery.data.search

import com.pocketgallery.data.text.BigramTokenizer
import java.util.Locale

/** Turns user input into FTS `MATCH` strings and semantic text per condition. */
object SearchQuery {

    /**
     * Splits [raw] into AND conditions on commas or semicolons (ASCII or
     * fullwidth). Spaces stay inside a condition so "red, metallic glasses"
     * means red AND "metallic glasses". Blank/duplicate conditions are dropped.
     */
    fun conditions(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        val part = StringBuilder()
        fun flush() {
            val text = part.toString().trim()
            part.setLength(0)
            if (text.isNotEmpty() && seen.add(text.lowercase())) out.add(text)
        }
        for (c in raw) {
            if (isSeparator(c)) flush() else part.append(c)
        }
        flush()
        return out
    }

    private fun isSeparator(c: Char): Boolean =
        c == ',' || c == '，' || c == ';' || c == '；'

    /** One FTS `MATCH` string per condition; every condition must match a photo. */
    fun matches(raw: String): List<String> =
        conditions(raw)
            .map { BigramTokenizer.segmentForQuery(it).trim() }
            .filter { it.isNotBlank() }

    /** Combined FTS string for callers that only need one expression. */
    fun match(raw: String): String? =
        matches(raw).joinToString(" ").trim().ifBlank { null }

    /**
     * Alternative FTS `MATCH` strings per condition. English plural tokens also
     * try their singular form ("glasses" → "glass", "photos" → "photo"), so a
     * natural query matches singular album/folder words (`glass_photos`)
     * without requiring the exact plural spelling. The original spelling is
     * always included; CJK tokens are unchanged.
     */
    fun matchVariants(raw: String): List<List<String>> =
        conditions(raw).map { part ->
            val tokens = BigramTokenizer.tokens(part)
            if (tokens.isEmpty()) return@map emptyList()
            val alts = tokens.map { token ->
                val singular = singularCandidate(token)
                if (singular != null) listOf(token, singular) else listOf(token)
            }
            var combinations = listOf(emptyList<String>())
            var overflow = false
            for (alt in alts) {
                val next = ArrayList<List<String>>(combinations.size * alt.size)
                for (prefix in combinations) {
                    for (word in alt) next.add(prefix + word)
                }
                if (next.size > MAX_MATCH_VARIANTS) {
                    overflow = true
                    break
                }
                combinations = next
            }
            if (overflow) {
                listOf(
                    tokens.joinToString(" "),
                    tokens.map { singularCandidate(it) ?: it }.joinToString(" "),
                ).distinct()
            } else {
                combinations.map { it.joinToString(" ") }.distinct()
            }
        }

    /**
     * Semantic query groups per condition: each group holds the translated
     * phrase plus its [SemanticQueryExpansions] variants (OR within a group).
     * Returns empty when any condition cannot be translated, so the semantic
     * half never silently drops a condition.
     */
    fun semanticGroups(raw: String): List<List<String>> {
        val parts = conditions(raw)
        if (parts.isEmpty()) return emptyList()
        val groups = ArrayList<List<String>>(parts.size)
        for (part in parts) {
            val base = semanticText(part) ?: return emptyList()
            val expanded = SemanticQueryExpansions.expand(base)
            if (expanded.isNotEmpty()) groups.add(expanded)
        }
        return groups
    }

    private const val MAX_MATCH_VARIANTS = 8

    /** English singular candidate for a plural ASCII token, or null. */
    internal fun singularCandidate(token: String): String? {
        if (token.length <= 3) return null
        if (token.any { it !in 'a'..'z' && it !in 'A'..'Z' }) return null
        val word = token.lowercase(Locale.ROOT)
        return when {
            // glasses -> glass, classes -> class
            word.endsWith("sses") -> word.dropLast(2)
            // boxes -> box, watches -> watch, dishes -> dish
            word.endsWith("ches") || word.endsWith("shes") ||
                word.endsWith("xes") || word.endsWith("zes") -> word.dropLast(2)
            // stories -> story
            word.length > 4 && word.endsWith("ies") -> word.dropLast(3) + "y"
            // photos -> photo, cases -> case (avoid class/status/analysis)
            word.endsWith("s") && !word.endsWith("ss") &&
                !word.endsWith("us") && !word.endsWith("is") -> word.dropLast(1)
            else -> null
        }
    }

    /**
     * Text handed to the CLIP text tower, or null when the query cannot be
     * meaningfully embedded. Latin queries pass through unchanged. CJK queries
     * are mapped through [ChineseVisualLexicon] first (the bundled tokenizer is
     * English-only); a query with no recognised concept returns null and the
     * caller stays lexical-only.
     */
    fun semanticText(raw: String): String? {
        if (raw.isBlank()) return null
        if (!hasUnsupportedSemanticScript(raw)) return raw
        return ChineseVisualLexicon.translate(raw)
    }

    /**
     * One CLIP input per condition, or empty when any condition cannot be
     * embedded meaningfully (so the semantic half never silently drops a
     * condition and returns photos that only match the others).
     */
    fun semanticTexts(raw: String): List<String> {
        val parts = conditions(raw)
        if (parts.isEmpty()) return emptyList()
        val texts = ArrayList<String>(parts.size)
        for (part in parts) {
            val text = semanticText(part) ?: return emptyList()
            if (text !in texts) texts.add(text)
        }
        return texts
    }

    /**
     * True when [raw] contains a script the bundled CLIP text tokenizer was not
     * trained on (Han, Hiragana, Katakana, Hangul). Its vocab is English-centric
     * and byte-level, so those queries degrade into rare byte fragments: on
     * device, "蓝色花纹布料" scored 0.916 against "股票行情截图" and 0.898 against
     * "一只狗" while the English equivalents scored ~0.55-0.58. Han queries are
     * translated through [ChineseVisualLexicon] before embedding; untranslated
     * scripts fall back to FTS-only.
     */
    fun hasUnsupportedSemanticScript(raw: String): Boolean {
        var i = 0
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            if (cp in 0x3040..0x30FF || // Hiragana + Katakana
                cp in 0x3400..0x4DBF || // CJK Extension A
                cp in 0x4E00..0x9FFF || // CJK Unified Ideographs
                cp in 0xF900..0xFAFF || // CJK Compatibility Ideographs
                cp in 0x20000..0x2FA1F || // CJK Extension B and later
                cp in 0x1100..0x11FF || // Hangul Jamo
                cp in 0xAC00..0xD7AF // Hangul Syllables
            ) {
                return true
            }
            i += Character.charCount(cp)
        }
        return false
    }
}
