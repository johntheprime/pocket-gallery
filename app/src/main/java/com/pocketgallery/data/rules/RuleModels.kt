package com.pocketgallery.data.rules

import com.google.gson.annotations.SerializedName
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.model.StyleTag
import java.time.Instant
import java.time.ZoneId

/**
 * Rule models (docs/PLAN.md phase 4). Serialized to JSON via Gson into
 * `rules.conditions_json` / `rules.actions_json`. Flat nullable-field shape
 * instead of polymorphic sealed classes keeps Gson round-trips trivial and
 * the builder UI simple; matching logic is pure and unit-tested.
 */
/** OCR result size for one photo, used by the OCR_TEXT rule condition. */
data class OcrStats(
    val lines: Int = 0,
    val chars: Int = 0,
) {
    companion object {
        val EMPTY = OcrStats()
    }
}

data class RuleCondition(
    val type: Type,
    val minKb: Long? = null,
    val maxKb: Long? = null,
    val month: Int? = null,
    val year: Int? = null,
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val style: StyleTag? = null,
    val albumId: Long? = null,
    val folder: String? = null,
    /** OCR_TEXT: minimum number of kept OCR lines. */
    val minLines: Int? = null,
    /** OCR_TEXT: minimum number of characters across all kept lines. */
    val minChars: Int? = null,
) {
    enum class Type { SIZE, DATE_MONTH, DATE_YEAR, DATE_RANGE, STYLE, ALBUM, FOLDER, OCR_TEXT }

    /**
     * @param albumIdsOfPhoto ids of ALL albums the photo belongs to, including
     *        the implicit bucket album of system albums.
     * @param ocrStats line/character counts from the stored OCR index.
     */
    fun matches(
        photo: PhotoEntity,
        albumIdsOfPhoto: Set<Long>,
        zone: ZoneId,
        ocrStats: OcrStats = OcrStats.EMPTY,
    ): Boolean =
        when (type) {
            Type.SIZE -> {
                val kb = photo.sizeBytes / 1024
                (minKb == null || kb >= minKb) && (maxKb == null || kb <= maxKb)
            }
            Type.DATE_MONTH -> {
                val d = Instant.ofEpochMilli(photo.dateTakenMs).atZone(zone)
                month != null && d.monthValue == month
            }
            Type.DATE_YEAR -> {
                val d = Instant.ofEpochMilli(photo.dateTakenMs).atZone(zone)
                year != null && d.year == year
            }
            Type.DATE_RANGE ->
                fromMs != null && toMs != null &&
                    photo.dateTakenMs in fromMs..toMs
            Type.STYLE -> style != null && StyleTag.from(photo.styleTag) == style
            Type.ALBUM -> albumId != null && albumId in albumIdsOfPhoto
            Type.FOLDER -> folder != null && folderMatches(photo.relativePath, folder)
            Type.OCR_TEXT -> {
                // At least one threshold must be set; both are minimums
                // (conjunction), matching the rule engine's other conditions.
                val hasThreshold = minLines != null || minChars != null
                hasThreshold &&
                    (minLines == null || ocrStats.lines >= minLines) &&
                    (minChars == null || ocrStats.chars >= minChars)
            }
            else -> false // unknown/null enum value from old JSON never matches
        }

    companion object {
        /** Folder segment/prefix match, case-insensitive (Blocklist semantics). */
        fun folderMatches(relativePath: String, folder: String): Boolean {
            val entry = folder.trim('/').lowercase()
            if (entry.isEmpty()) return false
            val path = relativePath.trim('/').lowercase()
            return if (entry.contains('/')) {
                path.startsWith("$entry/")
            } else {
                path.split('/').contains(entry)
            }
        }

        /** Pretty name for the builder UI, bilingual via the caller. */
        fun describeType(type: Type): String = type.name
    }
}

data class RuleAction(
    val type: Type,
    /** ADD_TO_ALBUM target album id. */
    val albumId: Long? = null,
    /** COMPRESS per-rule target, KB; null → global default. */
    val targetKb: Int? = null,
) {
    /**
     * DELETE is kept only so Gson can still read rules saved by older versions.
     * It is never offered in the editor and [RuleEngine] ignores it; removing
     * the constant would make Gson decode it to `null` and crash the Rules UI.
     */
    enum class Type {
        OCR, COMPRESS, ADD_TO_ALBUM, ARCHIVE, DELETE;

        companion object {
            /** Action types the user can still add to a rule. */
            val SELECTABLE = listOf(OCR, COMPRESS, ADD_TO_ALBUM, ARCHIVE)
        }
    }

    /** Same action appearing twice is redundant but harmless — dedupe. */
    fun sameIntent(other: RuleAction): Boolean =
        type == other.type &&
            (type != RuleAction.Type.ADD_TO_ALBUM || albumId == other.albumId)
}

/** Full rule payload for the editor; flattened into RuleEntity JSON. */
data class RulePayload(
    @SerializedName("conditions")
    val conditions: List<RuleCondition>,
    @SerializedName("actions")
    val actions: List<RuleAction>,
)
