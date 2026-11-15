package com.pocketgallery.data.search

import com.pocketgallery.data.text.BigramTokenizer

/** Turns user input into an FTS `MATCH` string, or null when there is none. */
object SearchQuery {

    fun match(raw: String): String? =
        BigramTokenizer.segmentForQuery(raw).trim().ifBlank { null }
}
