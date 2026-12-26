package com.pocketgallery.ui.compress

import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** Eligible months of one capture year, newest first. */
data class CompressMonthYear(
    val year: Int,
    val groups: List<CompressGroup>,
)

/**
 * Pure data shaping for the month and folder picker sheets, shared by the UI
 * and unit tests so selecting many months/directories stays predictable.
 */
object CompressPickerData {

    /** Groups eligible months by year, preserving newest-first order. */
    fun monthsByYear(groups: List<CompressGroup>): List<CompressMonthYear> {
        if (groups.isEmpty()) return emptyList()
        val byYear = LinkedHashMap<Int, MutableList<CompressGroup>>()
        for (group in groups) {
            byYear.getOrPut(group.year) { ArrayList() }.add(group)
        }
        return byYear.map { (year, list) -> CompressMonthYear(year, list) }
    }

    /** Short localized month name, e.g. "Dec" or "12月". */
    fun shortMonthLabel(month: Int, locale: Locale): String =
        Month.of(month.coerceIn(1, 12)).getDisplayName(TextStyle.SHORT, locale)

    /** Case-insensitive folder name/path search; blank query returns all groups. */
    fun filterFolders(groups: List<CompressGroup>, query: String): List<CompressGroup> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return groups
        return groups.filter { group ->
            group.folder.lowercase(Locale.ROOT).contains(q) ||
                group.path.lowercase(Locale.ROOT).contains(q)
        }
    }

    /** Additive "select all" for a (possibly searched) folder list. */
    fun selectAllFolders(
        visible: List<CompressGroup>,
        selected: Set<String>,
    ): Set<String> = selected + visible.mapTo(LinkedHashSet()) { it.key }
}
