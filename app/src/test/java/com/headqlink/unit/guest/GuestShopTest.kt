package com.headqlink.unit.guest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GuestShopTest {
    private val items = GuestShop.parse(File("src/main/assets/tienda/tienda.json").readText())

    @Test fun `free apps come from F-Droid with their checksum, the others have no file`() {
        assertTrue(items.count { it.free } >= 20)
        items.forEach {
            assertTrue(it.pkg, GuestStore.safeName(it.pkg) && it.cat in GuestShop.SHELVES)
            if (it.free) assertTrue(it.pkg, it.url.startsWith("https://f-droid.org/repo/") && it.sha256.length == 64 && it.license.isNotEmpty())
            else assertTrue(it.pkg, it.sha256.isEmpty())
        }
        assertEquals(items.size, items.map { it.pkg }.toSet().size)
    }

    @Test fun `a list from outside cannot send the car elsewhere`() {
        fun list(url: String, sha: String = "a".repeat(64), pkg: String = "a.b") = GuestShop.parse(
            """{"rev":5,"abiertas":[{"pkg":"$pkg","name":"X","cat":"web","size":10,"sha256":"$sha","url":"$url"}],"otras":[]}""").size
        assertEquals(1, list("https://f-droid.org/repo/x.apk"))
        assertEquals(0, list("https://example.com/x.apk"))
        assertEquals(0, list("http://f-droid.org/repo/x.apk"))
        assertEquals(0, list("https://f-droid.org/repo/x.apk", sha = ""))
        assertEquals(0, list("https://f-droid.org/repo/x.apk", pkg = "../x"))
        assertEquals(5L, GuestShop.rev("""{"rev":5}"""))
        assertEquals(0L, GuestShop.rev("nada"))
    }

    @Test fun `search and shelves`() {
        assertEquals(listOf("org.videolan.vlc"), GuestShop.find(items, null, " VLC ").map { it.pkg })
        val maps = GuestShop.find(items, "mapas", "")
        assertTrue(maps.first().free && !maps.last().free && maps.all { it.cat == "mapas" })
    }

    @Test fun `the button of each card`() {
        val vlc = items.first { it.pkg == "org.videolan.vlc" }
        val waze = items.first { it.pkg == "com.waze" }
        assertEquals(GuestShop.State.GET, GuestShop.state(vlc, null))
        assertEquals(GuestShop.State.UPDATE, GuestShop.state(vlc, vlc.code - 1))
        assertEquals(GuestShop.State.OPEN, GuestShop.state(vlc, vlc.code))
        assertEquals(GuestShop.State.BRING, GuestShop.state(waze, null))
        assertEquals(GuestShop.State.OPEN, GuestShop.state(waze, 0))
    }
}
