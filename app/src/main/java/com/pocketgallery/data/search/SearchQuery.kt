package com.pocketgallery.data.search

import com.pocketgallery.data.text.BigramTokenizer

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
