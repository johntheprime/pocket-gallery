package com.pocketgallery.data.search

/**
 * Recent-query history: newest first, one entry per query (case-insensitive),
 * capped at [MAX_ENTRIES]. Pure so the dedupe/cap/round-trip rules are testable
 * without DataStore.
 */
object SearchHistory {

    const val MAX_ENTRIES = 5

    /** Newest [query] first; re-running an old query moves it back to the top. */
    fun add(existing: List<String>, query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return existing.take(MAX_ENTRIES)
        return (listOf(trimmed) + existing.filterNot { it.equals(trimmed, ignoreCase = true) })
            .take(MAX_ENTRIES)
    }

    /** Removes one entry (used by the per-row × button). */
    fun remove(existing: List<String>, query: String): List<String> =
        existing.filterNot { it.equals(query, ignoreCase = true) }

    /** One query per line; queries are single-line, blanks are dropped. */
    fun encode(entries: List<String>): String =
        entries.asSequence()
            .map { it.replace('\n', ' ').trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_ENTRIES)
            .joinToString("\n")

    fun decode(raw: String?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        val out = ArrayList<String>(MAX_ENTRIES)
        for (line in raw.lineSequence()) {
            val entry = line.trim()
            if (entry.isEmpty()) continue
            if (out.any { it.equals(entry, ignoreCase = true) }) continue
            out.add(entry)
            if (out.size == MAX_ENTRIES) break
        }
        return out
    }
}
