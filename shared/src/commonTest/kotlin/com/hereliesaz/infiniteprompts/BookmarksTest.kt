package com.hereliesaz.infiniteprompts

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BookmarksTest {
    private class MapStore : KeyValueStore {
        val m = HashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
    }

    @Test fun savesHttpsPagesOnceAndDropsTheFragment() {
        val b = Bookmarks(MapStore())
        assertTrue(b.add("https://example.com/art#top"))
        assertFalse(b.add("https://example.com/art"))
        assertEquals(listOf("https://example.com/art"), b.all())
    }

    @Test fun refusesWhatIsNotAnHttpsPage() {
        val b = Bookmarks(MapStore())
        assertFalse(b.add(null))
        assertFalse(b.add("http://example.com/"))
        assertFalse(b.add("javascript:alert(1)"))
        assertTrue(b.all().isEmpty())
    }

    @Test fun keepsOnlyTheNewestAndCanRemove() {
        val b = Bookmarks(MapStore())
        for (i in 1..25) b.add("https://site$i.example.com/")
        assertEquals(Bookmarks.MAX, b.all().size)
        assertEquals("https://site25.example.com/", b.all().last())
        b.remove("https://site25.example.com/")
        assertFalse("https://site25.example.com/" in b.all())
    }
}
