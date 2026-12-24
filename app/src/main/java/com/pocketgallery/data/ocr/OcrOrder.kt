package com.pocketgallery.data.ocr

import com.pocketgallery.data.db.entity.PhotoEntity

/**
 * OCR priority order: newly synced / modified photos first, then newest capture
 * date, then highest MediaStore id. Matches `PhotoDao.pendingOcrIds` so a
 * selection OCR batch also starts from the latest photos.
 */
object OcrOrder {
    val comparator: Comparator<PhotoEntity> = compareByDescending<PhotoEntity> { it.dateModifiedMs }
        .thenByDescending { it.dateTakenMs }
        .thenByDescending { it.id }
}
