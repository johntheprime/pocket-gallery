package com.pocketgallery.ui.gallery

import android.content.Intent
import com.pocketgallery.data.db.entity.PhotoEntity

/**
 * Batch share through the system chooser (`ACTION_SEND_MULTIPLE`). The app
 * stays offline: the target app receives read access to the MediaStore URIs,
 * no INTERNET permission is involved.
 */
object BatchShare {

    /** One MIME type for the whole batch; mixed selections use the wildcard. */
    fun mimeTypeFor(photos: List<PhotoEntity>): String {
        val hasImage = photos.any { !it.isVideo }
        val hasVideo = photos.any { it.isVideo }
        return when {
            hasImage && hasVideo -> "*/*"
            hasVideo -> "video/*"
            else -> "image/*"
        }
    }

    fun intent(photos: List<PhotoEntity>): Intent {
        val uris = ArrayList(photos.map { photoUri(it) })
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mimeTypeFor(photos)
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Numbered fallback name for exports when the original already exists. */
    fun numberedName(name: String, attempt: Int): String {
        if (attempt <= 0) return name
        val dot = name.lastIndexOf('.')
        return if (dot > 0) {
            name.substring(0, dot) + " ($attempt)" + name.substring(dot)
        } else {
            "$name ($attempt)"
        }
    }
}
