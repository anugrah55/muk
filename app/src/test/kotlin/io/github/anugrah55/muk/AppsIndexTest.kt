package io.github.anugrah55.muk

import org.junit.Assert.*
import org.junit.Test

class AppsIndexTest {
    private val list = listOf("one" to "notes", "one" to "noteslite",
        "two" to "notesplus", "three" to "podcasts")
    @Test fun closestDistinctApplicationWins() {
        assertEquals("one",Apps.choose(list,"Notes"))
        assertEquals("three",Apps.choose(list,"podcats"))
        assertEquals("two",Apps.choose(list,"two"))
        assertNull(Apps.choose(list,"not"))
        assertNull(Apps.choose(list,"no"))
        assertNull(Apps.choose(list,"..."))
    }
}
