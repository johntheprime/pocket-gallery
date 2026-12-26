package com.pocketgallery

import com.pocketgallery.data.settings.ResultLimit
import org.junit.Assert.assertEquals
import org.junit.Test

class ResultLimitTest {

    @Test
    fun `supported presets and all are preserved`() {
        assertEquals(200, ResultLimit.sanitize(200))
        assertEquals(500, ResultLimit.sanitize(500))
        assertEquals(1000, ResultLimit.sanitize(1000))
        assertEquals(ResultLimit.ALL, ResultLimit.sanitize(ResultLimit.ALL))
    }

    @Test
    fun `unknown values fall back to the default cap`() {
        assertEquals(ResultLimit.DEFAULT, ResultLimit.sanitize(-1))
        assertEquals(ResultLimit.DEFAULT, ResultLimit.sanitize(999))
        assertEquals(ResultLimit.DEFAULT, ResultLimit.sanitize(Int.MAX_VALUE))
    }

    @Test
    fun `all maps to an unbounded topK limit`() {
        assertEquals(Int.MAX_VALUE, ResultLimit.effective(ResultLimit.ALL))
        assertEquals(200, ResultLimit.effective(200))
        assertEquals(1000, ResultLimit.effective(1000))
    }

    @Test
    fun `apply caps finite limits and keeps every item for all`() {
        val items = (1..1200).toList()
        assertEquals(items.take(500), ResultLimit.apply(items, 500))
        assertEquals(items.take(1000), ResultLimit.apply(items, 1000))
        assertEquals(items, ResultLimit.apply(items, ResultLimit.ALL))
        assertEquals(items.take(ResultLimit.DEFAULT), ResultLimit.apply(items, 999))
    }
}
