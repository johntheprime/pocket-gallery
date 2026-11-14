package com.pocketgallery

import com.pocketgallery.data.media.Blocklist
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocklistTest {

    @Test
    fun `entry with slash blocks path prefix and subtree`() {
        val entries = setOf("Pictures/Private")
        assertTrue(Blocklist.isBlocked("Pictures/Private", entries))
        assertTrue(Blocklist.isBlocked("Pictures/Private/sub/a.jpg", entries))
        assertFalse(Blocklist.isBlocked("Pictures/PrivateStuff/a.jpg", entries))
    }

    @Test
    fun `bare entry matches any path segment`() {
        val entries = setOf("WeChatBackup")
        assertTrue(Blocklist.isBlocked("Download/WeChatBackup/img.jpg", entries))
        assertFalse(Blocklist.isBlocked("Download/WeChatBackupOld/img.jpg", entries))
    }

    @Test
    fun `matching is case insensitive and slash tolerant`() {
        assertTrue(Blocklist.isBlocked("DCIM/Secrets", setOf("dcim/secrets/")))
        assertTrue(Blocklist.isBlocked("DCIM/Secrets/x.jpg", setOf("/DCIM/Secrets")))
    }

    @Test
    fun `empty inputs never block`() {
        assertFalse(Blocklist.isBlocked("DCIM", emptySet()))
        assertFalse(Blocklist.isBlocked("", setOf("DCIM")))
    }
}
