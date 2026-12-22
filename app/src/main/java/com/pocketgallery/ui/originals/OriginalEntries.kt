package com.pocketgallery.ui.originals

import com.pocketgallery.data.db.entity.PhotoEntity
import java.time.Instant
import java.time.ZoneId

enum class OriginalGrouping { MONTH, YEAR, FOLDER }

/**
 * One kept original copy paired with the compressed photo it backs up. Group
 * metadata (folder/app, month/year) comes from the compressed target because
 * the backup row itself lives in the PocketGallery Originals album.
 */
data class OriginalEntry(
    val backup: PhotoEntity,
    val target: PhotoEntity?,
) {
    val backupId: Long get() = backup.id
    val targetId: Long? get() = target?.id
    val bytes: Long get() = backup.sizeBytes
    val dateTakenMs: Long get() = backup.dateTakenMs

    /** A batch restore is possible only for a still-linked compressed photo. */
    val restorable: Boolean
        get() {
            val t = target ?: return false
            return t.compressedAtMs != null &&
                backup.backupOfPhotoId == t.id &&
                t.originalBackupId == backup.id
        }

    /** App/folder bucket the compressed photo still lives in. */
    val folder: String
        get() = target?.bucketName?.takeIf { it.isNotBlank() }
            ?: backup.bucketName.takeIf { it.isNotBlank() }
            ?: "—"

    val folderPath: String
        get() = (target?.relativePath ?: backup.relativePath).trim('/')

    val displayName: String
        get() = target?.displayName?.takeIf { it.isNotBlank() } ?: backup.displayName
}

data class OriginalGroup(
    val key: String,
    val year: Int = 0,
    val month: Int = 0,
    val folder: String = "",
    val entries: List<OriginalEntry>,
) {
    val ids: List<Long> get() = entries.map { it.backupId }
    val bytes: Long get() = entries.sumOf { it.bytes }
}

/** Groups originals by month, year or folder (app/place). Pure and testable. */
object OriginalGroups {

    fun group(
        entries: List<OriginalEntry>,
        grouping: OriginalGrouping,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<OriginalGroup> {
        if (entries.isEmpty()) return emptyList()
        return when (grouping) {
            OriginalGrouping.MONTH -> {
                val buckets = LinkedHashMap<String, MutableList<OriginalEntry>>()
                for (entry in entries.sortedByDescending { it.dateTakenMs }) {
                    val date = Instant.ofEpochMilli(entry.dateTakenMs).atZone(zone)
                    val key = "%04d-%02d".format(date.year, date.monthValue)
                    buckets.getOrPut(key) { ArrayList() }.add(entry)
                }
                buckets.map { (key, list) ->
                    val date = Instant.ofEpochMilli(list.first().dateTakenMs).atZone(zone)
                    OriginalGroup(
                        key = "month-$key",
                        year = date.year,
                        month = date.monthValue,
                        entries = list,
                    )
                }
            }
            OriginalGrouping.YEAR -> {
                val buckets = LinkedHashMap<Int, MutableList<OriginalEntry>>()
                for (entry in entries.sortedByDescending { it.dateTakenMs }) {
                    val year = Instant.ofEpochMilli(entry.dateTakenMs).atZone(zone).year
                    buckets.getOrPut(year) { ArrayList() }.add(entry)
                }
                buckets.map { (year, list) ->
                    OriginalGroup(
                        key = "year-$year",
                        year = year,
                        entries = list,
                    )
                }
            }
            OriginalGrouping.FOLDER -> {
                val buckets = LinkedHashMap<String, MutableList<OriginalEntry>>()
                for (entry in entries.sortedByDescending { it.dateTakenMs }) {
                    buckets.getOrPut(entry.folder) { ArrayList() }.add(entry)
                }
                buckets.entries
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key })
                    .map { (folder, list) ->
                        OriginalGroup(
                            key = "folder-$folder",
                            folder = folder,
                            entries = list,
                        )
                    }
            }
        }
    }
}
