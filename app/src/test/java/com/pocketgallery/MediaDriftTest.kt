package com.pocketgallery

import com.pocketgallery.data.media.StoreMeta
import com.pocketgallery.data.media.dirGroupKey
import com.pocketgallery.data.media.selectPathsToScan
import com.pocketgallery.data.media.findMediaDrift
import com.pocketgallery.data.media.isImageFileName
import com.pocketgallery.data.media.relativeFilePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaDriftTest {

    private fun store(id: Long, name: String, dir: String = "Pictures/glass_photos/") =
        StoreMeta(id, dir, name, 1_700_000_000_000L, 1000L)

    @Test
    fun `ghost rows and replacement files in the same folder are both reported`() {
        // Exact device scenario: MediaStore kept 0480/0481.jpg whose files were
        // replaced by model-named files on disk, leaving 0 overlap.
        val store = listOf(store(11, "0481.jpg"), store(12, "0480.jpg"))
        val disk = mapOf("Pictures/glass_photos/" to setOf("01_2.jpg", "02_1.jpg"))

        val drift = findMediaDrift(store, disk) { false }

        assertEquals(listOf("Pictures/glass_photos/01_2.jpg", "Pictures/glass_photos/02_1.jpg"), drift.unscanned)
        assertEquals(listOf(11L, 12L), drift.ghostIds)
    }

    @Test
    fun `matching rows are neither scanned nor removed and partially replaced folder keeps survivors`() {
        val store = listOf(store(1, "a.jpg"), store(2, "gone.jpg"))
        val disk = mapOf("Pictures/glass_photos/" to setOf("a.jpg", "b.jpg"))

        val drift = findMediaDrift(store, disk) { false }

        assertEquals(listOf("Pictures/glass_photos/b.jpg"), drift.unscanned)
        assertEquals(listOf(2L), drift.ghostIds)
    }

    @Test
    fun `a row missing from a stale directory listing is kept when file still exists on disk`() {
        val store = listOf(store(1, "a.jpg"))
        val disk = mapOf("Pictures/glass_photos/" to emptySet<String>())

        val drift = findMediaDrift(store, disk) { true }

        assertTrue(drift.unscanned.isEmpty())
        assertTrue(drift.ghostIds.isEmpty())
    }

    @Test
    fun `directories without a successful listing never produce ghosts`() {
        val store = listOf(store(1, "a.jpg", dir = "DCIM/Camera/"))

        val drift = findMediaDrift(store, emptyMap<String, Set<String>>()) { false }

        assertTrue(drift.ghostIds.isEmpty())
        assertTrue(drift.unscanned.isEmpty())
    }

    @Test
    fun `case-only filename difference is not re-scanned`() {
        val store = listOf(store(1, "IMG_01.JPG"))
        val disk = mapOf("Pictures/glass_photos/" to setOf("img_01.jpg"))

        val drift = findMediaDrift(store, disk) { true }

        assertTrue(drift.unscanned.isEmpty())
        assertTrue(drift.ghostIds.isEmpty())
    }

    @Test
    fun `image file filter accepts common still formats and rejects videos and hidden files`() {
        assertTrue(isImageFileName("c1.JPG"))
        assertTrue(isImageFileName("a.jpeg"))
        assertTrue(isImageFileName("1.png"))
        assertTrue(isImageFileName("shot.HEIC"))
        assertFalse(isImageFileName("clip.mp4"))
        assertFalse(isImageFileName(".nomedia"))
        assertFalse(isImageFileName(".hidden.jpg"))
        assertFalse(isImageFileName("noext"))
    }

    @Test
    fun `relative path join handles trailing slash or missing slash`() {
        assertEquals("Pictures/a.jpg", relativeFilePath("Pictures", "a.jpg"))
        assertEquals("Pictures/a.jpg", relativeFilePath("Pictures/", "a.jpg"))
    }

    @Test
    fun `directory casing split never produces phantom unscanned files`() {
        // Regression for B92: casefold FUSE exposes DCIM/Camera and DCIM/camera
        // as the same directory (same inode), while MediaStore rows carry mixed
        // relativePath casing. Both listings return all disk files.
        val store = listOf(
            store(1, "IMG_0001.jpg", dir = "DCIM/Camera/"),
            store(2, "IMG_0002.jpg", dir = "DCIM/Camera/"),
            store(3, "IMG_0003.jpg", dir = "DCIM/camera/"),
        )
        val allDisk = setOf("IMG_0001.jpg", "IMG_0002.jpg", "IMG_0003.jpg")
        val disk = linkedMapOf(
            "DCIM/Camera/" to allDisk,
            "DCIM/camera/" to allDisk,
        )

        val drift = findMediaDrift(store, disk) { false }

        assertTrue(drift.unscanned.isEmpty())
        assertTrue(drift.ghostIds.isEmpty())
    }

    @Test
    fun `merged case alias directories report each new file only once and still find real ghosts`() {
        val store = listOf(
            store(1, "Keep.JPG", dir = "DCIM/Camera/"),
            store(2, "Gone.jpg", dir = "DCIM/Camera/"),
        )
        val disk = linkedMapOf(
            "DCIM/Camera/" to setOf("Keep.JPG"),
            "DCIM/camera/" to setOf("Keep.JPG", "BrandNew.jpg"),
        )

        val drift = findMediaDrift(store, disk) { false }

        assertEquals(listOf("DCIM/Camera/BrandNew.jpg"), drift.unscanned)
        assertEquals(listOf(2L), drift.ghostIds)
    }

    @Test
    fun `selectPathsToScan skips paths already attempted inside cooldown and prunes case duplicates`() {
        val attempts = mutableMapOf<String, Long>()
        val first = selectPathsToScan(
            listOf("DCIM/Camera/a.jpg", "dcim/camera/A.JPG", "DCIM/Camera/b.jpg"),
            attempts,
            nowMs = 1_000L,
            cooldownMs = 60_000L,
        )
        assertEquals(listOf("DCIM/Camera/a.jpg", "DCIM/Camera/b.jpg"), first)

        // Immediate follow-up sync submits nothing new; cooldown expiry allows retry.
        assertTrue(
            selectPathsToScan(first, attempts, nowMs = 60_500L, cooldownMs = 60_000L).isEmpty(),
        )
        val afterCooldown = selectPathsToScan(
            first,
            attempts,
            nowMs = 62_000L,
            cooldownMs = 60_000L,
        )
        assertEquals(first, afterCooldown)
    }

    @Test
    fun `dirGroupKey normalizes slashes and case`() {
        assertEquals(dirGroupKey("DCIM/Camera/"), dirGroupKey("dcim/camera"))
    }
}
