package com.pocketgallery.data.ocr

/**
 * Parsed provenance of `ocr_lines.engine_version` ("<engine>/<filter>").
 * Pure (no Android types) so photo info, the comparison sheet and unit tests
 * all share one parser (docs/MULTI-OCR-PLAN.md §1).
 */
data class OcrEngineAttribution(
    /** Null only for unrecognized/legacy tokens; UI then shows [rawToken]. */
    val choice: OcrEngineChoice?,
    /** Model tag without engine prefix, e.g. "PP-OCRv6 tiny" or "16.0.1". */
    val modelDetail: String?,
    val customModel: Boolean = false,
    /** Version token without the `/filter-*` suffix (for fallback display). */
    val rawToken: String,
) {
    val key: String get() = "${choice?.key ?: rawToken}:$modelDetail:$customModel"
}

sealed interface OcrAttributionSummary {
    object None : OcrAttributionSummary
    data class Single(val engine: OcrEngineAttribution) : OcrAttributionSummary
    data class Mixed(val engines: List<OcrEngineAttribution>) : OcrAttributionSummary
}

object OcrEngineAttributionParser {
    private const val BUNDLED_PADDLE_VERSION = "paddleocr-v5-mobile"
    private const val BUNDLED_PADDLE_V6_VERSION = "paddleocr-v6-tiny"
    private const val PADDLE_PREFIX = "paddleocr-"
    private const val MLKIT_PREFIX = "mlkit-zh-"
    private const val MLKIT_GENERIC_PREFIX = "mlkit-"
    private const val MIUI_PREFIX = "miui-"

    fun fromVersion(engineVersion: String): OcrEngineAttribution {
        val token = engineVersion.substringBefore('/').trim()
        return when {
            token == BUNDLED_PADDLE_VERSION -> OcrEngineAttribution(
                choice = OcrEngineChoice.PADDLE,
                modelDetail = "PP-OCRv5 mobile",
                customModel = false,
                rawToken = token,
            )
            token == BUNDLED_PADDLE_V6_VERSION -> OcrEngineAttribution(
                choice = OcrEngineChoice.PADDLE,
                modelDetail = "PP-OCRv6 tiny",
                customModel = false,
                rawToken = token,
            )
            token.startsWith(PADDLE_PREFIX) -> OcrEngineAttribution(
                choice = OcrEngineChoice.PADDLE,
                modelDetail = token.removePrefix(PADDLE_PREFIX).ifBlank { null },
                customModel = true,
                rawToken = token,
            )
            token.startsWith(MLKIT_PREFIX) -> OcrEngineAttribution(
                choice = OcrEngineChoice.MLKIT,
                modelDetail = token.removePrefix(MLKIT_PREFIX).ifBlank { null },
                rawToken = token,
            )
            token.startsWith(MLKIT_GENERIC_PREFIX) -> OcrEngineAttribution(
                choice = OcrEngineChoice.MLKIT,
                modelDetail = token.removePrefix(MLKIT_GENERIC_PREFIX).ifBlank { null },
                rawToken = token,
            )
            token.startsWith(MIUI_PREFIX) -> OcrEngineAttribution(
                choice = OcrEngineChoice.MIUI,
                modelDetail = null,
                rawToken = token,
            )
            else -> OcrEngineAttribution(
                choice = null,
                modelDetail = token.ifBlank { null },
                rawToken = token,
            )
        }
    }

    /** Summarizes every engine_version found on a photo's saved lines. */
    fun summarize(engineVersions: Collection<String>): OcrAttributionSummary {
        val parsed = engineVersions.map(::fromVersion).distinctBy { it.key }
        return when (parsed.size) {
            0 -> OcrAttributionSummary.None
            1 -> OcrAttributionSummary.Single(parsed.first())
            else -> OcrAttributionSummary.Mixed(parsed)
        }
    }
}
