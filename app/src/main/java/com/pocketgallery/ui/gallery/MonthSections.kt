package com.pocketgallery.ui.gallery

import com.pocketgallery.data.db.entity.PhotoEntity
import java.time.Instant
import java.time.ZoneId

/**
 * Month-grouped grid sections (docs/PLAN.md phase 2). Input is the gallery
 * query (already ordered by dateTakenMs DESC); output keeps that order and
 * collapses consecutive photos into year/month buckets.
 */
data class MonthSection(
    val year: Int,
    val month: Int,
    val photos: List<PhotoEntity>,
    /** First section of a new year → render a standalone year header. */
    val firstOfYear: Boolean = false,
) {
    /** Renders via the locale's `month_pattern` resource. */
    fun label(pattern: String): String = String.format(pattern, year, month)
}

object MonthSections {

    /**
     * Grid item index → section, for the fast-scroll month hint.
     *
     * The gallery grid emits, per section, an optional year-gap item, a month
     * header item and then one item per photo — so the mapping is a simple
     * run-length scan. Indices outside the grid clamp to the nearest section.
     */
    fun sectionAtItem(sections: List<MonthSection>, itemIndex: Int): MonthSection? {
        if (sections.isEmpty()) return null
        if (itemIndex <= 0) return sections.first()
        var start = 0
        for (section in sections) {
            val count = (if (section.firstOfYear) 1 else 0) + 1 + section.photos.size
            if (itemIndex < start + count) return section
            start += count
        }
        return sections.last()
    }

    fun group(
        photos: List<PhotoEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<MonthSection> {
        if (photos.isEmpty()) return emptyList()
        val out = ArrayList<MonthSection>()
        var current: MutableList<PhotoEntity>? = null
        var curYear = Int.MIN_VALUE
        var curMonth = Int.MIN_VALUE
        for (photo in photos) {
            val date = Instant.ofEpochMilli(photo.dateTakenMs).atZone(zone)
            if (date.year != curYear || date.monthValue != curMonth) {
                curYear = date.year
                curMonth = date.monthValue
                current = ArrayList()
                val firstOfYear = out.isEmpty() || out.last().year != curYear
                out.add(MonthSection(curYear, curMonth, current, firstOfYear))
            }
            current!!.add(photo)
        }
        return out
    }

    /**
     * Gallery sections: like [group], but the newest gallery year gets no
     * standalone year header — its month labels already carry the year, and
     * it is the year the user is actively browsing.
     *
     * Keyed on the newest year in the library, NOT the wall-clock year: a
     * `Year.now()` check re-showed the header for the whole previous year on
     * every January 1 (B105 regression — the "2026" header reappeared above
     * "2026年12月" the moment the clock rolled to 2027). Older years keep
     * their year header as the history boundary marker.
     */
    fun forGallery(photos: List<PhotoEntity>, zone: ZoneId = ZoneId.systemDefault()): List<MonthSection> {
        val sections = group(photos, zone)
        val newestYear = sections.firstOrNull()?.year ?: return sections
        return sections.map { section ->
            if (section.firstOfYear && section.year == newestYear) {
                section.copy(firstOfYear = false)
            } else {
                section
            }
        }
    }
}
