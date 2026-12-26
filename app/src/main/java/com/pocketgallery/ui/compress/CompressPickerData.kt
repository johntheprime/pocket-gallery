package com.pocketgallery.ui.compress

import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/** Eligible months of one capture year, newest first. */
data class CompressMonthYear(
    val year: Int,
    val groups: List<CompressGroup>,
) {
    val photoCount: Int get() = groups.sumOf { it.photos.size }
}

/** How the folder picker orders its directories. */
enum class FolderSort {
    /** Most photos first, then by name. */
    COUNT,

    /** Folder name A–Z (then path). */
    NAME,
}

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

    /** True when every month of [yearGroups] is currently selected. */
    fun isYearSelected(selected: Set<String>, yearGroups: List<CompressGroup>): Boolean =
        yearGroups.isNotEmpty() && yearGroups.all { it.key in selected }

    /** Select every month of one year, or clear them all when the whole year is selected. */
    fun toggleYear(selected: Set<String>, yearGroups: List<CompressGroup>): Set<String> {
        val keys = yearGroups.mapTo(LinkedHashSet()) { it.key }
        return if (isYearSelected(selected, yearGroups)) selected - keys else selected + keys
    }

    /** Orders folders by photo count (descending) or by folder name. */
    fun sortFolders(groups: List<CompressGroup>, sort: FolderSort): List<CompressGroup> =
        when (sort) {
            FolderSort.COUNT -> groups.sortedWith(
                compareByDescending<CompressGroup> { it.photos.size }
                    .thenBy { it.folder.lowercase(Locale.ROOT) }
                    .thenBy { it.path.lowercase(Locale.ROOT) },
            )
            FolderSort.NAME -> groups.sortedWith(
                compareBy<CompressGroup> { it.folder.lowercase(Locale.ROOT) }
                    .thenBy { it.path.lowercase(Locale.ROOT) },
            )
        }
}
