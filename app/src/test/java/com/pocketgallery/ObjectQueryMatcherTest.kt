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
    fun `matches simplified and traditional chinese queries`() {
        assertEquals(
            listOf("car", "traffic light"),
            ObjectQueryMatcher.matchingLabels("路口的红绿灯和汽车", labels),
        )
        assertEquals(
            listOf("car", "traffic light"),
            ObjectQueryMatcher.matchingLabels("路口的紅綠燈和汽車", labels),
        )
        assertEquals(listOf("person"), ObjectQueryMatcher.matchingLabels("一个人", labels))
        assertEquals(listOf("person"), ObjectQueryMatcher.matchingLabels("一個人", labels))
    }

    @Test
    fun `longer chinese aliases win over shorter embedded ones`() {
        assertEquals(
            listOf("hot dog"),
            ObjectQueryMatcher.matchingLabels("热狗", listOf("dog", "hot dog")),
        )
        assertEquals(
            listOf("dog"),
            ObjectQueryMatcher.matchingLabels("小狗", listOf("dog", "hot dog")),
        )
    }

    @Test
    fun `matches english synonyms`() {
        val objects = listOf(
            "bicycle", "car", "couch", "cell phone", "refrigerator", "hot dog",
            "traffic light", "potted plant", "sports ball", "teddy bear",
        )
        assertEquals(listOf("bicycle"), ObjectQueryMatcher.matchingLabels("bike", objects))
        assertEquals(listOf("car"), ObjectQueryMatcher.matchingLabels("automobile", objects))
        assertEquals(listOf("couch"), ObjectQueryMatcher.matchingLabels("sofa", objects))
        assertEquals(
            listOf("cell phone"),
            ObjectQueryMatcher.matchingLabels("mobile phone", objects),
        )
        assertEquals(listOf("refrigerator"), ObjectQueryMatcher.matchingLabels("fridge", objects))
        assertEquals(listOf("hot dog"), ObjectQueryMatcher.matchingLabels("hotdog", objects))
        assertEquals(
            listOf("traffic light"),
            ObjectQueryMatcher.matchingLabels("stoplight", objects),
        )
        assertEquals(listOf("potted plant"), ObjectQueryMatcher.matchingLabels("houseplant", objects))
        assertEquals(listOf("sports ball"), ObjectQueryMatcher.matchingLabels("ball", objects))
        assertEquals(listOf("teddy bear"), ObjectQueryMatcher.matchingLabels("teddy", objects))
    }

    @Test
    fun `returns the original stored label so database lookup still matches`() {
        assertEquals(
            listOf("Dog"),
            ObjectQueryMatcher.matchingLabels("狗", listOf("Dog")),
        )
        assertEquals(
            listOf("Traffic Light"),
            ObjectQueryMatcher.matchingLabels("红绿灯", listOf("Traffic Light")),
        )
    }

    @Test
    fun `localized stored labels match english queries`() {
        assertEquals(listOf("狗"), ObjectQueryMatcher.matchingLabels("dog", listOf("狗")))
        assertEquals(listOf("汽车"), ObjectQueryMatcher.matchingLabels("car", listOf("汽车")))
    }

    @Test
    fun `custom labels still match their own text`() {
        assertEquals(
            listOf("Widget"),
            ObjectQueryMatcher.matchingLabels("my widget", listOf("Widget")),
        )
    }

    @Test
    fun `blank query matches nothing`() {
        assertTrue(ObjectQueryMatcher.matchingLabels("   ", labels).isEmpty())
        assertTrue(ObjectQueryMatcher.matchingLabels("dog", emptyList()).isEmpty())
    }
}
