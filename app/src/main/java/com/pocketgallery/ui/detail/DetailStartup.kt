package com.pocketgallery.ui.detail

import com.pocketgallery.data.db.entity.PhotoEntity

/**
 * Seeds the viewer from the list already on screen, preserving the caller's
 * photo order and dropping ids that were not provided.
 */
internal fun seedDetailPhotos(
    photoIds: List<Long>,
    initialPhotos: List<PhotoEntity>,
): List<PhotoEntity> {
    if (initialPhotos.isEmpty()) return emptyList()
    val byId = initialPhotos.associateBy { it.id }
    return photoIds.mapNotNull { byId[it] }
}
