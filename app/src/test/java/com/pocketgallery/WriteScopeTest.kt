package com.pocketgallery

import com.pocketgallery.data.db.entity.PhotoEntity
import com.pocketgallery.data.rules.PlannedChange
import com.pocketgallery.data.rules.RuleAction
import com.pocketgallery.data.rules.WriteScope
import org.junit.Assert.assertEquals
import org.junit.Test

class WriteScopeTest {

    private fun photo(id: Long, video: Boolean = false) = PhotoEntity(
        id = id,
        bucketId = "b",
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        displayName = "$id.jpg",
        mime = if (video) "video/mp4" else "image/jpeg",
        isVideo = video,
        width = 100,
        height = 100,
        sizeBytes = 1,
        dateTakenMs = 0,
        dateModifiedMs = 0,
    )

    @Test
    fun `only compressing images need write consent`() {
        val plans = listOf(
            PlannedChange(photo(1), listOf(RuleAction(RuleAction.Type.COMPRESS))),
            PlannedChange(photo(2), listOf(RuleAction(RuleAction.Type.OCR))),
            PlannedChange(photo(3, video = true), listOf(RuleAction(RuleAction.Type.COMPRESS))),
            PlannedChange(photo(4), listOf(RuleAction(RuleAction.Type.COMPRESS))),
            PlannedChange(photo(4), listOf(RuleAction(RuleAction.Type.ARCHIVE))),
        )
        assertEquals(listOf(1L, 4L), WriteScope.compressPhotoIds(plans))
    }

    @Test
    fun `plans without compression need no compress consent`() {
        val plans = listOf(
            PlannedChange(photo(1), listOf(RuleAction(RuleAction.Type.ARCHIVE))),
        )
        assertEquals(emptyList<Long>(), WriteScope.compressPhotoIds(plans))
    }

    @Test
    fun `archive moves need write consent too`() {
        val plans = listOf(
            PlannedChange(photo(1), listOf(RuleAction(RuleAction.Type.ARCHIVE))),
            PlannedChange(photo(2), listOf(RuleAction(RuleAction.Type.OCR))),
            PlannedChange(photo(3), listOf(RuleAction(RuleAction.Type.COMPRESS))),
            PlannedChange(photo(4), listOf(RuleAction(RuleAction.Type.COMPRESS))),
        )
        assertEquals(listOf(1L, 3L, 4L), WriteScope.writePhotoIds(plans))
        assertEquals(
            emptyList<Long>(),
            WriteScope.writePhotoIds(
                listOf(PlannedChange(photo(9, video = true), listOf(RuleAction(RuleAction.Type.ARCHIVE)))),
            ),
        )
    }
}
