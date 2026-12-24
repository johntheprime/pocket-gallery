package com.pocketgallery.ui.detail

/**
 * Content-aware rules for joining OCR visual lines when copying text. OCR
 * returns one row per visual line; geometry (see [OcrSelection]) handles most
 * soft wraps, while these rules keep meaningful breaks (short lines, list
 * items, sentence ends) and join obvious continuations (similar line lengths
 * or continuation punctuation) even when the boxes suggest a break.
 */
object OcrSmartJoin {
    /** Lines shorter than this stay on their own line. */
    const val MIN_LONG_LINE_CHARS = 5

    /** Lines whose lengths differ by at most this are treated as a wrap. */
    const val LENGTH_TOLERANCE = 3

    private val numberedList = Regex(
        """^(?:\(\s*\d{1,3}\s*\)|（\s*\d{1,3}\s*）|\d{1,3}\s*(?:[.)）．、:：](?!\d)|[-–—](?=\s))|\d{1,2}\s+).*$""",
    )
    private val cjkNumberedList = Regex(
        """^(?:\(\s*[一二三四五六七八九十百]{1,3}\s*\)|（\s*[一二三四五六七八九十百]{1,3}\s*）|[一二三四五六七八九十百]{1,3}\s*[、.．)）]).*$""",
    )
    private val bulletLine = Regex(
        """^(?:[•·●○▪◦‣∙※★☆■□▶►]\s*|[-*+–—]\s+).*$""",
    )
    private val circledNumber = Regex("""^[①-⑳⑴-⒇⒈-⒛㈠-㈩].*$""")

    // Sentence-ending punctuation across the languages OCR commonly sees.
    private const val SENTENCE_ENDINGS = "。！？!?；;：:….．｡،؛؟။"
    private const val CONTINUATION_ENDINGS = ",，、-–—/／([{（【「『《〈"
    private const val TRAILING_QUOTES = "”’\"'」』】》〉）)"

    private fun trimmedLength(text: String): Int {
        val t = text.trim()
        return t.codePointCount(0, t.length)
    }

    fun isShort(text: String): Boolean = trimmedLength(text) < MIN_LONG_LINE_CHARS

    /** Whether a line starts a numbered/bulleted list item. */
    fun startsListMarker(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        return numberedList.matches(t) ||
            cjkNumberedList.matches(t) ||
            bulletLine.matches(t) ||
            circledNumber.matches(t)
    }

    /** Whether a line ends a sentence/paragraph and should keep its break. */
    fun endsSentence(text: String): Boolean {
        val last = lastVisibleChar(text) ?: return false
        return last in SENTENCE_ENDINGS
    }

    /** Whether a line visibly continues onto the next one. */
    fun endsContinuation(text: String): Boolean {
        val last = lastVisibleChar(text) ?: return false
        return last in CONTINUATION_ENDINGS
    }

    private fun lastVisibleChar(text: String): Char? {
        val t = text.trimEnd()
        var end = t.length
        while (end > 0 && t[end - 1] in TRAILING_QUOTES) end--
        return if (end > 0) t[end - 1] else null
    }

    /**
     * Two normal-length lines with almost the same width are visual wraps,
     * even when OCR boxes report an explicit line break.
     */
    fun similarLength(prev: String, next: String): Boolean {
        val a = trimmedLength(prev)
        val b = trimmedLength(next)
        if (a < MIN_LONG_LINE_CHARS || b < MIN_LONG_LINE_CHARS) return false
        return kotlin.math.abs(a - b) <= LENGTH_TOLERANCE
    }

    /** A much shorter line followed by a long one starts a new line/paragraph. */
    fun isMuchShorter(prev: String, next: String): Boolean {
        val a = trimmedLength(prev)
        val b = trimmedLength(next)
        return b - a >= 6 && a * 2 <= b
    }

    /**
     * A shorter next line that ends with sentence punctuation completes the
     * current (longer) line — the last wrapped line of a sentence.
     */
    fun isSentenceTail(prev: String, next: String): Boolean {
        val a = trimmedLength(prev)
        val b = trimmedLength(next)
        return a >= MIN_LONG_LINE_CHARS && b < a &&
            endsSentence(next) && !endsSentence(prev)
    }

    /**
     * Final break decision for two consecutive OCR lines.
     *
     * Hard rules win over geometry: side-by-side cells never join; a much
     * shorter line before a long one starts a new line; a numbered/bulleted
     * list item starts a new line; a short line ending sentence punctuation
     * after a longer line continues it (no break). Continuation punctuation
     * and similar line lengths also join even when geometry inserted a break.
     * Otherwise the geometry decision is kept.
     */
    fun isHardBreak(
        prevText: String,
        nextText: String,
        geometryHardBreak: Boolean,
        sideBySide: Boolean = false,
    ): Boolean {
        val prev = prevText.trim()
        val next = nextText.trim()
        if (prev.isEmpty() || next.isEmpty()) return true
        if (sideBySide) return true
        if (startsListMarker(next)) return true
        if (endsContinuation(prev)) return false
        if (isMuchShorter(prev, next)) return true
        if (isSentenceTail(prev, next)) return false
        if (isShort(prev) || isShort(next)) return true
        if (endsSentence(prev)) return true
        if (similarLength(prev, next)) return false
        return geometryHardBreak
    }

    /**
     * Smart whole-text copy without box geometry: joins only clear
     * continuations and keeps the remaining breaks conservatively.
     */
    fun joinLines(lines: List<String>): String {
        val out = StringBuilder()
        var prevText: String? = null
        for (text in lines) {
            if (text.isBlank()) continue
            val prev = prevText
            if (out.isNotEmpty() && prev != null) {
                if (isHardBreak(prev, text, geometryHardBreak = true)) {
                    out.append('\n')
                } else if (OcrSelection.needsSpaceBetween(out.last(), text.trim().first())) {
                    out.append(' ')
                }
            }
            out.append(text.trim())
            prevText = text
        }
        return out.toString()
    }
}
