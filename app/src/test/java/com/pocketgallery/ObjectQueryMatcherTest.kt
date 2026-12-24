package com.pocketgallery

import com.pocketgallery.data.search.ObjectQueryMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectQueryMatcherTest {

    private val labels = listOf("person", "dog", "car", "traffic light", "hot dog")

    @Test
    fun `matches whole words only`() {
        assertEquals(listOf("dog"), ObjectQueryMatcher.matchingLabels("dog on grass", labels))
        assertEquals(emptyList<String>(), ObjectQueryMatcher.matchingLabels("card holder", labels))
    }

    @Test
    fun `matches multi-word labels and is case-insensitive`() {
        assertEquals(
            listOf("hot dog", "traffic light"),
            ObjectQueryMatcher.matchingLabels("A TRAFFIC LIGHT beside a Hot Dog", labels),
        )
    }

    @Test
    fun `blank query matches nothing`() {
        assertTrue(ObjectQueryMatcher.matchingLabels("   ", labels).isEmpty())
        assertTrue(ObjectQueryMatcher.matchingLabels("dog", emptyList()).isEmpty())
    }
}
