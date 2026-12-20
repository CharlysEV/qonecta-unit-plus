package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #207: each website keeps its own letter size and engine. */
class WebSiteMemoryTest {

    @Test
    fun siteIgnoresWwwAndMobilePrefixes() {
        assertEquals("youtube.com", WebSiteMemory.siteOf("https://m.youtube.com/watch?v=x"))
        assertEquals("youtube.com", WebSiteMemory.siteOf("https://www.youtube.com/"))
        assertEquals("rai.it", WebSiteMemory.siteOf("https://rai.it"))
        assertNull(WebSiteMemory.siteOf("not a url"))
        assertNull(WebSiteMemory.siteOf(null))
    }

    @Test
    fun rememberedChoicesWinOverTheGeneralOnes() {
        var map = WebSiteMemory.remember(emptyMap(), "https://www.youtube.com/", alt = true)
        map = WebSiteMemory.remember(map, "https://m.youtube.com/feed", textZoom = 150)
        map = WebSiteMemory.remember(map, "https://ads.example.com/a", alt = false)
        val back = WebSiteMemory.parse(WebSiteMemory.toJson(map))
        assertEquals(150 to true, WebSiteMemory.resolve(back, "https://youtube.com/x", 100, false))
        assertEquals(125 to false, WebSiteMemory.resolve(back, "https://ads.example.com/b", 125, true))
        // A site never changed follows the general choice.
        assertEquals(175 to true, WebSiteMemory.resolve(back, "https://other.org", 175, true))
    }

    @Test
    fun keepsAtMostTheNewestSites() {
        var map: Map<String, WebSiteMemory.Site> = emptyMap()
        for (i in 0 until WebSiteMemory.MAX_SITES + 5) map = WebSiteMemory.remember(map, "https://s$i.com", textZoom = 125)
        assertEquals(WebSiteMemory.MAX_SITES, map.size)
        assertTrue(map.containsKey("s${WebSiteMemory.MAX_SITES + 4}.com"))
        assertTrue(!map.containsKey("s0.com"))
    }

    @Test
    fun badDataIsIgnored() {
        assertTrue(WebSiteMemory.parse("{oops").isEmpty())
        assertTrue(WebSiteMemory.parse(null).isEmpty())
    }
}
