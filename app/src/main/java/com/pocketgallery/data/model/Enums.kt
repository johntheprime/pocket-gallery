package com.pocketgallery.data.model

/**
 * OCR lifecycle of a photo row.
 *
 * [WATERMARK_ONLY] means OCR ran, every line was filtered out by the watermark
 * filter (date/time stamps, short corner text, ...), so the photo has no
 * meaningful text. It is terminal, like [DONE].
 */
enum class OcrStatus {
    NOT_RUN,
    RUNNING,
    DONE,
    WATERMARK_ONLY,
    FAILED,
    ;

    companion object {
        fun from(name: String?): OcrStatus = entries.firstOrNull { it.name == name } ?: NOT_RUN
    }
}

/**
 * Coarse content classification, written by the indexer (cheap hints) and
 * refined by the OCR pipeline (text density). Doubles as a rule condition
 * (phase 4) and a search facet (phase 5).
 */
enum class StyleTag {
    UNKNOWN,
    SCREENSHOTISH,
    PLAIN_PHOTO,
    HEAVY_TEXT,
    WATERMARK_ONLY,
    ;

    companion object {
        fun from(name: String?): StyleTag = entries.firstOrNull { it.name == name } ?: UNKNOWN
    }
}
