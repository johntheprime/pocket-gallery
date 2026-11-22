@file:Suppress("UNNECESSARY_WHEN_ELSE") // defensive null/unknown enum branches
package com.pocketgallery.data.rules

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.db.entity.RuleEntity
import java.time.ZoneId

/**
 * Rule matching engine (docs/PLAN.md phase 4). Matching is CUMULATIVE: ALL
 * enabled rules matching a photo apply, in display order; a photo can be
 * OCR'd by rule A and compressed by rule B (locked decision). Duplicate
 * action intents collapse so dry-run previews stay readable.
 */
object RuleEngine {

    private val gson = Gson()

    /**
     * Gson maps an unknown enum value to `null` without throwing, so a JSON
     * array cannot be trusted to contain non-null, known entries. Decode each
     * element defensively and drop anything we can no longer honour. This is
     * what keeps an old rule (or a hand-edited payload) from crashing the UI.
     */
    fun decodeConditions(json: String): List<RuleCondition> = runCatching {
        JsonParser.parseString(json).asJsonArray.mapNotNull { element ->
            readCondition(element)
        }
    }.getOrDefault(emptyList())

    fun decodeActions(json: String): List<RuleAction> = runCatching {
        JsonParser.parseString(json).asJsonArray.mapNotNull { element ->
            readAction(element)
        }
    }.getOrDefault(emptyList())

    /** Validate the enum name *before* Gson allocates a Kotlin object. */
    private fun readCondition(element: JsonElement): RuleCondition? {
        val typeName = element.asJsonObjectOrNull()?.get("type")?.stringOrNull() ?: return null
        val type = runCatching { RuleCondition.Type.valueOf(typeName) }.getOrNull() ?: return null
        val value = runCatching { gson.fromJson(element, RuleCondition::class.java) }.getOrNull()
            ?: return null
        // Gson can bypass the non-null constructor, so compare reflectively.
        return value.takeIf { runCatching { it.type == type }.getOrDefault(false) }
    }

    private fun readAction(element: JsonElement): RuleAction? {
        val typeName = element.asJsonObjectOrNull()?.get("type")?.stringOrNull() ?: return null
        val type = runCatching { RuleAction.Type.valueOf(typeName) }.getOrNull() ?: return null
        if (type !in RuleAction.Type.SELECTABLE) return null
        val value = runCatching { gson.fromJson(element, RuleAction::class.java) }.getOrNull()
            ?: return null
        return value.takeIf { runCatching { it.type == type }.getOrDefault(false) }
    }

    private fun JsonElement.asJsonObjectOrNull() =
        takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonElement.stringOrNull() =
        takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    fun encodeConditions(conditions: List<RuleCondition>): String = gson.toJson(conditions)

    fun encodeActions(actions: List<RuleAction>): String = gson.toJson(actions)

    fun decodePayload(conditionsJson: String, actionsJson: String): RulePayload =
        RulePayload(decodeConditions(conditionsJson), decodeActions(actionsJson))

    /** One photo's cumulative action plan (deduped, display order). */
    fun evaluate(
        photo: PhotoEntity,
        rules: List<RuleEntity>,
        albumIdsOfPhoto: Set<Long>,
        zone: ZoneId,
        ocrStats: OcrStats = OcrStats.EMPTY,
    ): List<RuleAction> {
        val out = ArrayList<RuleAction>()
        for (rule in rules.filter { it.enabled }) {
            val conditions = decodeConditions(rule.conditionsJson)
            val actions = decodeActions(rule.actionsJson)
            if (actions.isEmpty()) continue
            // ALL conditions of a rule must match (rule = conjunction).
            val matches = conditions.all { it.matches(photo, albumIdsOfPhoto, zone, ocrStats) }
            if (matches) {
                for (action in actions) {
                    if (out.none { it.sameIntent(action) }) out.add(action)
                }
            }
        }
        return out
    }

    /** What a photo would look like after its plan is applied. */
    data class PhotoProjection(
        val ocr: Boolean = false,
        /** True when a COMPRESS action is present, even without a target. */
        val compress: Boolean = false,
        /** Explicit target; null = use the global default. */
        val compressKb: Int? = null,
        val addToAlbums: List<Long> = emptyList(),
        val archive: Boolean = false,
    )

    @Suppress("UNNECESSARY_WHEN_ELSE") // defensive against null enum values from old JSON
    fun project(actions: List<RuleAction>): PhotoProjection {
        var ocr = false
        var compress = false
        var compressKb: Int? = null
        val albums = ArrayList<Long>()
        var archive = false
        for (a in actions) {
            when (a.type) {
                RuleAction.Type.OCR -> ocr = true
                RuleAction.Type.COMPRESS -> {
                    compress = true
                    // First explicit target wins; null = global default.
                    if (compressKb == null) compressKb = a.targetKb
                }
                RuleAction.Type.ADD_TO_ALBUM -> a.albumId?.let { if (it !in albums) albums.add(it) }
                RuleAction.Type.ARCHIVE -> archive = true
                // Kept only for old saved rules; never executes a delete.
                RuleAction.Type.DELETE -> Unit
                else -> Unit // null/unknown values from malformed JSON are ignored
            }
        }
        return PhotoProjection(ocr, compress, compressKb, albums, archive)
    }
}
