package com.pocketgallery.data.db.entity

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Content table backing the FTS search index. One row per (photo, source):
 * kind = "OCR" (recognized text), "FILENAME", or "ALBUM" (one per album the
 * photo belongs to). `content` is already bigram-segmented by
 * [com.pocketgallery.data.text.BigramTokenizer.segmentForIndex] — vanilla FTS
 * tokenizers can't segment CJK, so we tokenize ourselves and let the simple
 * tokenizer split on the spaces.
 */
@Entity(
    tableName = "search_doc",
    indices = [
        Index("photoId"),
        Index("kind"),
    ],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = PhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = androidx.room.ForeignKey.CASCADE,
        ),
    ],
)
data class SearchDocEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoId: Long,
    val kind: String,
    val content: String,
)

/**
 * FTS index over [SearchDocEntity]. Room has no @Fts5 entity support, so this
 * is FTS4 external content — same recall with our own bigram tokenization,
 * which is what actually matters for CJK (docs/CONTEXT.md §2, §6).
 *
 * Room generates sync triggers on `search_doc`, so keeping rows in the
 * content table is enough. Queries hit this via [com.pocketgallery.data.db.dao.SearchDao].
 */
@Fts4(contentEntity = SearchDocEntity::class)
@Entity(tableName = "search_index")
data class SearchIndexEntity(
    val content: String,
)
