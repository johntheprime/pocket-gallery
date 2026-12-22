package com.pocketgallery.ui.compress

import com.pocketgallery.data.db.entity.PhotoEntity
import java.time.Instant
import java.time.ZoneId

/**
 * One way to slice the eligible compression batch: a capture month or a folder
 * (app bucket + relative path). Pure and unit-tested so the hub's grouping
 * matches the gallery's date semantics.
 */
data class CompressGroup(
    val key: String,
    val year: Int = 0,
    val month: Int = 0,
    /** Folder label (bucket name) for folder groups. */
    val folder: String = "",
    /** Relative path of the folder (folder groups), e.g. DCIM/Camera. */
    val path: String = "",
    val photos: List<PhotoEntity>,
)

object CompressGroups {

    /** Eligible photos grouped by capture month, newest month first. */
    fun byMonth(
        photos: List<PhotoEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<CompressGroup> {
        if (photos.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<String, MutableList<PhotoEntity>>()
        for (photo in photos.sortedByDescending { it.dateTakenMs }) {
            val date = Instant.ofEpochMilli(photo.dateTakenMs).atZone(zone)
            val key = "%04d-%02d".format(date.year, date.monthValue)
            buckets.getOrPut(key) { ArrayList() }.add(photo)
        }
        return buckets.map { (key, list) ->
            val date = Instant.ofEpochMilli(list.first().dateTakenMs).atZone(zone)
            CompressGroup(
                key = "month-$key",
                year = date.year,
                month = date.monthValue,
                photos = list,
            )
        }
    }

    /**
     * Eligible photos grouped by folder. Two buckets with the same display name
     * but different paths stay separate groups; the path is always shown so the
     * user can tell them apart.
     */
    fun byFolder(photos: List<PhotoEntity>): List<CompressGroup> {
        if (photos.isEmpty()) return emptyList()
        val buckets = LinkedHashMap<String, MutableList<PhotoEntity>>()
        for (photo in photos) {
            val folder = photo.bucketName.takeIf { it.isNotBlank() } ?: "—"
            val path = photo.relativePath.trim('/')
            buckets.getOrPut("$folder|$path") { ArrayList() }.add(photo)
        }
        return buckets.entries
            .sortedWith(
                compareBy<Map.Entry<String, MutableList<PhotoEntity>>> {
                    it.value.first().bucketName.lowercase()
                }.thenBy { it.value.first().relativePath.lowercase() },
            )
            .map { (key, list) ->
                val first = list.first()
                CompressGroup(
                    key = "folder-$key",
                    folder = first.bucketName.takeIf { it.isNotBlank() } ?: "—",
                    path = first.relativePath.trim('/').ifEmpty { "/" },
                    photos = list,
                )
            }
    }
}
