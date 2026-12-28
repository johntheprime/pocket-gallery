package com.pocketgallery.ui.detail

import com.pocketgallery.data.db.entity.PhotoEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Pages kept loaded on each side of the current page in the viewer. */
const val PAGE_PREFETCH_RADIUS = 2

/**
 * Pure window math for lazy detail paging: "Link neighbor photos" can span a
 * 20k+ library, so only the ids are loaded up front and full rows are fetched
 * for a small window around the current page.
 */
object DetailPageMath {

    fun window(size: Int, center: Int, radius: Int): IntRange {
        if (size <= 0 || radius < 0 || center !in 0 until size) return IntRange.EMPTY
        val from = (center - radius).coerceAtLeast(0)
        val to = (center + radius).coerceAtMost(size - 1)
        return from..to
    }

    fun missingIds(
        ids: List<Long>,
        center: Int,
        radius: Int,
        loaded: Set<Long>,
    ): List<Long> = window(ids.size, center, radius)
        .mapNotNull { ids.getOrNull(it) }
        .filterNot { it in loaded }
        .distinct()
}

/**
 * Viewer page source: ordered photo ids plus only the full rows loaded so far.
 * Keeping the id list separate from [loaded] lets the viewer switch to the full
 * gallery order in one lightweight id query and fetch full rows around the
 * current page as it is browsed, instead of materializing every row up front.
 */
class DetailPages(
    initialIds: List<Long>,
    initialPhotos: List<PhotoEntity>,
) {
    private val _ids = MutableStateFlow(initialIds)
    val ids: StateFlow<List<Long>> = _ids

    private val _loaded = MutableStateFlow(initialPhotos.associateBy { it.id })
    val loaded: StateFlow<Map<Long, PhotoEntity>> = _loaded

    fun setIds(ids: List<Long>, photos: List<PhotoEntity> = emptyList()) {
        putAll(photos)
        _ids.value = ids
    }

    fun put(photo: PhotoEntity) {
        _loaded.update { it + (photo.id to photo) }
    }

    fun putAll(photos: List<PhotoEntity>) {
        if (photos.isEmpty()) return
        val byId = photos.associateBy { it.id }
        _loaded.update { it + byId }
    }

    fun get(id: Long): PhotoEntity? = _loaded.value[id]
}
