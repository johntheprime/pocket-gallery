package com.pocketgallery.data.search

import com.pocketgallery.data.text.BigramTokenizer

/** Turns user input into an FTS `MATCH` string, or null when there is none. */
object SearchQuery {

    fun match(raw: String): String? =
        BigramTokenizer.segmentForQuery(raw).trim().ifBlank { null }

    /**
     * True when [raw] contains a script the bundled CLIP text tokenizer was not
     * trained on (Han, Hiragana, Katakana, Hangul). Its vocab is English-centric
     * and byte-level, so those queries degrade into rare byte fragments: on
     * device, "蓝色花纹布料" scored 0.916 against "股票行情截图" and 0.898 against
     * "一只狗" while the English equivalents scored ~0.55-0.58. The text vector
     * therefore carries no usable meaning and the semantic half only injects
     * noise, so callers fall back to FTS-only for these queries.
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
