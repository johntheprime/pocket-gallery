package com.pocketgallery.data.rules

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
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
    // getParameterized avoids depending on the generic superclass signature
    // of an anonymous TypeToken (R8 can strip it in release builds).
    private val conditionsType =
        TypeToken.getParameterized(List::class.java, RuleCondition::class.java).type
    private val actionsType =
        TypeToken.getParameterized(List::class.java, RuleAction::class.java).type
    private val payloadType = RulePayload::class.java

    fun decodeConditions(json: String): List<RuleCondition> =
        runCatching { gson.fromJson<List<RuleCondition>>(json, conditionsType) }
            .getOrDefault(emptyList())

    fun decodeActions(json: String): List<RuleAction> =
        runCatching { gson.fromJson<List<RuleAction>>(json, actionsType) }
            .getOrDefault(emptyList())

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
        val delete: Boolean = false,
    )

    fun project(actions: List<RuleAction>): PhotoProjection {
        var ocr = false
        var compress = false
        var compressKb: Int? = null
        val albums = ArrayList<Long>()
        var archive = false
        var delete = false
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
                RuleAction.Type.DELETE -> delete = true
            }
        }
        return PhotoProjection(ocr, compress, compressKb, albums, archive, delete)
    }
}
