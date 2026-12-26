package com.pocketgallery.ui.gallery

import com.pocketgallery.data.db.entity.PhotoEntity

/**
 * The first gallery flow value is null until Room emits its snapshot, so a
 * genuinely empty library is the only case that shows the empty hint.
 */
internal fun showGalleryEmptyHint(photos: List<PhotoEntity>?): Boolean =
    photos != null && photos.isEmpty()
