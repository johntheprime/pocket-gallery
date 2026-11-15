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
}
