package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Accesos de la Web editables (#149): quitar los de serie y añadir los propios. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [33], manifest = Config.NONE, application = android.app.Application::class)
class WebFavoritesTest {
    @Test
    fun addressesAreCompleted() {
        assertEquals("https://www.raiplay.it", WebFavorites.normalizeUrl(" www.raiplay.it/ "))
        assertEquals("http://192.168.1.10:8123", WebFavorites.normalizeUrl("http://192.168.1.10:8123"))
        assertNull(WebFavorites.normalizeUrl("rai play"))
        assertNull(WebFavorites.normalizeUrl("raiplay"))
        assertNull(WebFavorites.normalizeUrl(""))
    }

    @Test
    fun nameFallsBackToTheHost() {
        assertEquals("raiplay.it", WebFavorites.titleFor("", "https://www.raiplay.it"))
        assertEquals("Rai", WebFavorites.titleFor(" Rai ", "https://www.raiplay.it"))
    }

    @Test
    fun customAndHiddenRoundTrip() {
        val list = WebFavorites.add(emptyList(), WebFavorites.Custom("Rai", "https://www.raiplay.it"))
        val again = WebFavorites.add(list, WebFavorites.Custom("RaiPlay", "https://www.raiplay.it"))
        assertEquals(1, again.size)
        assertEquals("RaiPlay", WebFavorites.parseCustom(WebFavorites.customToJson(again)).single().title)
        val hidden = setOf("https://www.electromaps.com/mapa")
        assertEquals(hidden, WebFavorites.parseHidden(WebFavorites.hiddenToJson(hidden)))
        assertEquals(emptyList<WebFavorites.Custom>(), WebFavorites.parseCustom("no json"))
    }
}
