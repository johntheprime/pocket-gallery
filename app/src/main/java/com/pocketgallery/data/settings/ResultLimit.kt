package com.pocketgallery.data.settings

/**
 * User-configurable cap for "Find similar" and each search result section.
 * The default stays at 200; larger presets or [ALL] raise the candidate window
 * for both semantic ranking and exact text hits.
 */
object ResultLimit {

    /** Stored value meaning "no cap". */
    const val ALL = 0

    const val DEFAULT = 200

    val OPTIONS = listOf(DEFAULT, 500, 1000, ALL)

    /** Unknown or legacy values fall back to the default cap. */
    fun sanitize(value: Int): Int = if (value in OPTIONS) value else DEFAULT

    /**
     * Numeric cap for `VectorMath.topK` and SQL `LIMIT`. [ALL] becomes
     * [Int.MAX_VALUE] because `topK` treats a non-positive k as "no results".
     */
    fun effective(value: Int): Int {
        val sanitized = sanitize(value)
        return if (sanitized == ALL) Int.MAX_VALUE else sanitized
    }

    /** Trims an already-filtered/sorted result list to the configured cap. */
    fun <T> apply(items: List<T>, value: Int): List<T> {
        val sanitized = sanitize(value)
        return if (sanitized == ALL) items else items.take(sanitized)
    }
}
