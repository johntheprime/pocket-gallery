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

/**
 * True when the caller's seed already contains every requested id in order,
 * so the viewer can paint immediately without re-reading the same rows from
 * Room (opening from the gallery or search results always supplies them).
 */
internal fun seedCoversRequest(
    photoIds: List<Long>,
    seed: List<PhotoEntity>,
): Boolean = seed.isNotEmpty() && seed.map { it.id } == photoIds
