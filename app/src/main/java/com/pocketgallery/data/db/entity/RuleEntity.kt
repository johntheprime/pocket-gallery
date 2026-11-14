package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A user rule: ordered list of conditions + actions, serialized as JSON.
 *
 * Matching is cumulative: ALL enabled rules matching a photo apply, in
 * [sortOrder] (a photo can be OCR'd by rule A and compressed by rule B).
 * Conditions/actions JSON schema lives in phase 4's RuleModels; the DB only
 * stores opaque strings so the schema can evolve without migrations.
 */
@Entity(
    tableName = "rules",
    indices = [Index("sortOrder")],
)
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int,
    val enabled: Boolean = true,
    /** Serialized List<RuleCondition>. */
    val conditionsJson: String,
    /** Serialized List<RuleAction>. */
    val actionsJson: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)
