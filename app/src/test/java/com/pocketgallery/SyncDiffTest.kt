package com.pocketgallery

import com.pocketgallery.data.media.IndexedMeta
import com.pocketgallery.data.media.StoreMeta
import com.pocketgallery.data.media.planSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDiffTest {

    private fun store(
        id: Long,
        path: String = "DCIM/Camera/",
        name: String = "IMG_$id.jpg",
        modifiedMs: Long = 1_700_000_000_000L,
        size: Long = 1000L,
    ) = StoreMeta(id, path, name, modifiedMs, size)

    private fun indexed(
        id: Long,
        path: String = "DCIM/Camera/",
        name: String = "IMG_$id.jpg",
        modifiedMs: Long = 1_700_000_000_000L,
        size: Long = 1000L,
        compressed: Boolean = false,
        isVideo: Boolean = false,
    ) = IndexedMeta(id, path, name, modifiedMs, size, compressed, isVideo)

    private val noHidden: (String) -> Boolean = { false }

    @Test
    fun `unchanged photos are never fetched or deleted`() {
        val plan = planSync(listOf(store(1), store(2)), listOf(indexed(1), indexed(2)), true, noHidden)
        assertTrue(plan.toFetch.isEmpty())
        assertTrue(plan.toDelete.isEmpty())
        assertEquals(0, plan.blocked)
    }

    @Test
    fun `gallery rename is detected even when id and modified date stay the same`() {
        val plan = planSync(
            store = listOf(store(1, name = "glasses_0481.jpg")),
            indexed = listOf(indexed(1, name = "0481.jpg")),
            storeComplete = true,
            isHiddenPath = noHidden,
        )
        assertEquals(listOf(1L), plan.toFetch)
        assertTrue(plan.toDelete.isEmpty())
    }

    @Test
    fun `move to another folder is detected`() {
        val plan = planSync(
            store = listOf(store(7, path = "Pictures/glass_photos/")),
            indexed = listOf(indexed(7, path = "Pictures/old_album/")),
            storeComplete = true,
            isHiddenPath = noHidden,
        )
        assertEquals(listOf(7L), plan.toFetch)
    }

    @Test
    fun `rows inserted with an older modified date are fetched as new`() {
        val plan = planSync(
            store = listOf(store(9, modifiedMs = 500L)),
            indexed = emptyList(),
            storeComplete = true,
            isHiddenPath = noHidden,
        )
        assertEquals(listOf(9L), plan.toFetch)
    }

    @Test
    fun `missing store rows are deleted when the scan completed`() {
        val plan = planSync(listOf(store(1)), listOf(indexed(1), indexed(2)), true, noHidden)
        assertEquals(listOf(2L), plan.toDelete)
    }

    @Test
    fun `failed store scan never deletes live rows but drops videos and hidden paths`() {
        val plan = planSync(
            store = emptyList(),
            indexed = listOf(
                indexed(1),
                indexed(2, isVideo = true),
                indexed(3, path = "DCIM/.nomedia/"),
            ),
            storeComplete = false,
            isHiddenPath = { it.contains(".nomedia") },
        )
        assertEquals(setOf(2L, 3L), plan.toDelete.toSet())
        assertTrue(plan.toFetch.isEmpty())
    }

    @Test
    fun `photo moved into a hidden folder is deleted from the index and counted as blocked`() {
        val plan = planSync(
            store = listOf(store(4, path = "Private/")),
            indexed = listOf(indexed(4, path = "DCIM/Camera/")),
            storeComplete = true,
            isHiddenPath = { it == "Private/" },
        )
        assertEquals(listOf(4L), plan.toDelete)
        assertEquals(1, plan.blocked)
        assertTrue(plan.toFetch.isEmpty())
    }

    @Test
    fun `new photo inside a hidden folder is neither indexed nor deleted from the index`() {
        val plan = planSync(
            store = listOf(store(5, path = "DCIM/.nomedia/")),
            indexed = emptyList(),
            storeComplete = true,
            isHiddenPath = { it.contains(".nomedia") },
        )
        assertEquals(1, plan.blocked)
        assertTrue(plan.toFetch.isEmpty())
        assertTrue(plan.toDelete.isEmpty())
    }

    @Test
    fun `compressed photo keeps tolerating a one second modified date skew`() {
        val plan = planSync(
            store = listOf(store(8, modifiedMs = 1_700_000_001_000L)),
            indexed = listOf(indexed(8, modifiedMs = 1_700_000_000_000L, compressed = true)),
            storeComplete = true,
            isHiddenPath = noHidden,
        )
        assertTrue(plan.toFetch.isEmpty())
    }

    @Test
    fun `compressed photo with a size change is still fetched`() {
        val plan = planSync(
            store = listOf(store(8, size = 2000L)),
            indexed = listOf(indexed(8, size = 1000L, compressed = true)),
            storeComplete = true,
            isHiddenPath = noHidden,
        )
        assertEquals(listOf(8L), plan.toFetch)
    }
}
