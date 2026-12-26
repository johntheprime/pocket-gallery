package com.pocketgallery.ui.compress

import com.pocketgallery.data.db.entity.PhotoEntity
import java.time.ZoneId

/**
 * Combined batch conditions for the Compress hub. A null [minChars] means any
 * recognized text amount; empty [months]/[folders] mean every month/folder.
 * Dimensions intersect (a photo must match each active condition), while
 * multiple selected months or folders within one dimension are alternatives.
 */
data class CompressFilter(
    val minChars: Int? = null,
    val months: Set<String> = emptySet(),
    val folders: Set<String> = emptySet(),
) {
    val active: Boolean get() = minChars != null || months.isNotEmpty() || folders.isNotEmpty()

    /** True when the user chose anything beyond the recommended default threshold. */
    fun isCustom(defaultMinChars: Int): Boolean =
        this != CompressFilter(minChars = defaultMinChars)

    fun toggleMonth(key: String): CompressFilter =
        copy(months = if (key in months) months - key else months + key)

    fun toggleFolder(key: String): CompressFilter =
        copy(folders = if (key in folders) folders - key else folders + key)
}

/** Pure matcher for combined text, month and folder compression conditions. */
object CompressBatch {

    fun match(
        eligible: List<PhotoEntity>,
        stats: Map<Long, TextStats>,
        filter: CompressFilter,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<PhotoEntity> {
        if (eligible.isEmpty()) return emptyList()
        val minChars = filter.minChars
        return eligible.filter { photo ->
            val textOk = minChars == null ||
                CompressCandidates.isTextHeavy(stats[photo.id], minChars)
            val monthOk = filter.months.isEmpty() ||
                CompressGroups.monthKey(photo, zone) in filter.months
            val folderOk = filter.folders.isEmpty() ||
                CompressGroups.folderKey(photo) in filter.folders
            textOk && monthOk && folderOk
        }
    }
}
