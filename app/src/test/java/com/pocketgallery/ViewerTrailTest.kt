package com.pocketgallery

import com.pocketgallery.ui.detail.ViewerTrail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerTrailTest {

    @Test
    fun `unlimited roaming pushes and pops frames in order`() {
        val trail = ViewerTrail<String>()
        assertFalse(trail.canGoBack)
        assertNull(trail.pop())
        trail.push("search")
        trail.push("similar-grid")
        trail.push("neighbors-1")
        trail.push("similar-2")
        trail.push("neighbors-2")
        assertEquals(5, trail.depth)
        assertEquals("neighbors-2", trail.peek())
        assertEquals("neighbors-2", trail.pop())
        assertEquals("similar-2", trail.pop())
        assertEquals("neighbors-1", trail.pop())
        assertEquals("similar-grid", trail.pop())
        assertEquals("search", trail.pop())
        assertFalse(trail.canGoBack)
        assertNull(trail.pop())
    }

    @Test
    fun `clear drops every frame and reports whether a trail existed`() {
        val trail = ViewerTrail<Int>()
        assertFalse(trail.clear())
        trail.push(1)
        trail.push(2)
        assertTrue(trail.clear())
        assertTrue(trail.depth == 0)
        assertFalse(trail.canGoBack)
        assertFalse(trail.clear())
    }
}
