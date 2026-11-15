package com.pocketgallery.data.media

/**
 * System-album display names. `albums.name` is UNIQUE, while MediaStore may
 * contain several buckets with the same display name (or a custom album may
 * already use it), so every insert/rename needs a free name.
 */
object AlbumNames {

    fun uniqueFor(
        base: String,
        bucketId: String,
        taken: Collection<String>,
    ): String {
        val clean = base.ifBlank { "Album $bucketId" }
        if (clean !in taken) return clean
        var candidate = "$clean ($bucketId)"
        var n = 2
        while (candidate in taken) {
            candidate = "$clean ($bucketId-$n)"
            n++
        }
        return candidate
    }
}
