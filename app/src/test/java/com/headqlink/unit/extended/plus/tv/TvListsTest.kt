package com.headqlink.unit.extended.plus.tv

import android.app.Application
import com.headqlink.unit.extended.plus.PlusTvView.TvChannel
import com.headqlink.unit.extended.plus.XtreamApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.StringReader

/** Links, lists and what is kept of them. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [30], manifest = Config.NONE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class TvListsTest {

    private fun read(text: String, base: String? = null) = TvPlaylist.parse(text, 100, base)

    @Test
    fun `headers travel inside the link and come back`() {
        val packed = TvLinks.pack("http://h/a.m3u8", mapOf("User-Agent" to "My App/1.0 (a&b)", "Referer" to "https://x.y/z?a=1"))
        val l = TvLinks.parse(packed)
        assertEquals("http://h/a.m3u8", l.url)
        assertEquals("My App/1.0 (a&b)", l.headers["User-Agent"])
        assertEquals("https://x.y/z?a=1", l.headers["Referer"])
        assertEquals(TvLinks.MIME_HLS, l.mime)
        // Kodi writes them without encoding and with its own spelling
        val k = TvLinks.parse("http://h/v.ts|user-agent=VLC/3.0&http-referrer=http://r/")
        assertEquals(mapOf("User-Agent" to "VLC/3.0", "Referer" to "http://r/"), k.headers)
        // A bar that is part of the address is not a list of headers
        assertEquals("http://h/a|b.ts", TvLinks.parse("http://h/a|b.ts").url)
    }

    @Test
    fun `the format is told from the address`() {
        assertEquals(TvLinks.MIME_HLS, TvLinks.guessMime("https://h/x/playlist.M3U8?token=1"))
        assertEquals(TvLinks.MIME_HLS, TvLinks.guessMime("http://h/play.php?id=3&type=m3u8"))
        assertEquals(TvLinks.MIME_DASH, TvLinks.guessMime("https://h/manifest.mpd"))
        assertEquals(TvLinks.MIME_SS, TvLinks.guessMime("https://h/v.ism/Manifest"))
        assertNull(TvLinks.guessMime("http://h/live/u/p/12.ts"))
        assertNull(TvLinks.guessMime("http://h/12345"))
        assertNull(TvLinks.guessMime("rtsp://h/cam"))
        assertEquals("udp://239.0.0.1:1234", TvLinks.parse("udp://@239.0.0.1:1234").url)
    }

    @Test
    fun `a list, a channel and a web page are told apart`() {
        assertTrue(TvLinks.isDirectStream("http://h/film.mp4"))
        assertTrue(TvLinks.isDirectStream("rtmp://h/app/x"))
        assertTrue(TvLinks.isDirectStream("http://h/manifest.mpd|Referer=a"))
        assertFalse(TvLinks.isDirectStream("http://h/get.php?username=a&password=b&output=ts"))
        assertFalse(TvLinks.isDirectStream("http://h/lista.m3u"))
        assertFalse(TvLinks.isDirectStream("http://h/lista.m3u8"))
        assertEquals("https://m.youtube.com/watch?v=abc", TvLinks.webPage("https://youtu.be/abc?t=3"))
        assertNull(TvLinks.webPage("https://example.org/watch"))
        assertTrue(TvLinks.isFilm("http://h/movie/u/p/3.mkv"))
        assertFalse(TvLinks.isFilm("http://h/live/u/p/3.ts"))
    }

    @Test
    fun `an address never shows its user and password`() {
        for (u in listOf("http://prov.tv:80/get.php?username=ana&password=secreta", "http://ana:secreta@prov.tv/live/ana/secreta/3.ts", "http://prov.tv/movie/ana/secreta/9.mp4")) {
            val n = TvLinks.displayName(u)
            assertTrue(n, n.contains("prov.tv") && !n.contains("ana") && !n.contains("secreta"))
        }
        assertEquals("deportes · h.tv", TvLinks.displayName("https://www.h.tv/x/deportes.m3u"))
    }

    @Test
    fun `list with headers, spare links, groups and guide`() {
        val r = TvPlaylist.Reader("https://h.tv/dir/lista.m3u", 100)
        val text = """
            #EXTM3U url-tvg="https://g/a.xml.gz,https://g/b.xml"
            #EXTINF:-1 tvg-id="uno.es" tvg-logo="http://l/1.png" group-title="Cine, series",Uno, el primero
            #EXTVLCOPT:http-user-agent=Agente X
            #EXTVLCOPT:http-referrer=https://ref/
            http://a/1.m3u8
            #EXTINF:-1 group-title="Cine, series",Uno, el primero
            http://b/1.ts
            #EXTINF:-1,Relativo
            #EXTGRP:Otros
            canal/2.m3u8
            #EXTINF:-1,Tubo
            https://youtu.be/xyz
            #EXTHTTP:{"cookie":"a=b"}
            #EXTINF:-1,Galleta
            http://a/3.ts
        """.trimIndent()
        for (l in text.lines()) r.line(l)
        val c = r.channels()
        assertEquals(listOf("https://g/a.xml.gz", "https://g/b.xml"), r.epgUrls)
        assertEquals(listOf("Uno, el primero", "Relativo", "Tubo", "Galleta"), c.map { it.name })
        assertEquals("Cine, series", c[0].category)
        assertEquals("uno.es", c[0].epgId)
        assertEquals(2, c[0].urls.size)
        assertEquals(mapOf("User-Agent" to "Agente X", "Referer" to "https://ref/"), TvLinks.parse(c[0].urls[0]).headers)
        assertTrue("the headers of one link are not the next one's", TvLinks.parse(c[0].urls[1]).headers.isEmpty())
        assertEquals("https://h.tv/dir/canal/2.m3u8", c[1].urls[0])
        assertEquals("Otros", c[1].category)
        assertEquals("web:https://m.youtube.com/watch?v=xyz", c[2].urls[0])
        assertEquals("a=b", TvLinks.parse(c[3].urls[0]).headers["Cookie"])
        assertFalse(r.isStream)
    }

    @Test
    fun `channels without a name are not merged into one`() {
        assertEquals(3, read("http://a/1\nhttp://a/2\nhttp://a/3").size)
    }

    @Test
    fun `an address that was a channel is noticed`() {
        for (t in listOf("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\na.m3u8", "G@\u0000\u0010\u0001\u0002\u0003\u0004 video")) {
            val r = TvPlaylist.Reader("http://h/x", 10)
            for (l in t.split('\n')) if (!r.line(l)) break
            assertTrue(t.take(20), r.isStream)
            assertTrue(r.channels().isEmpty())
        }
    }

    @Test
    fun `pls and xspf`() {
        val pls = read("[playlist]\nFile1=http://a/1.ts\nTitle1=Uno\nLength1=-1\nFile2=http://a/dos.mp3\nNumberOfEntries=2")
        assertEquals(listOf("Uno", "dos · a"), pls.map { it.name })
        val x = read("<?xml version=\"1.0\"?><playlist xmlns=\"http://xspf.org/ns/0/\"><title>Mi lista</title><trackList><track><title>A &amp; B</title><location>http://a/1.m3u8</location></track><track><location>ftp://no</location></track></trackList></playlist>")
        assertEquals(listOf("A & B"), x.map { it.name })
    }

    @Test
    fun `favourites, recent and films are remembered`() {
        val app = RuntimeEnvironment.getApplication()
        val s = TvStore(app)
        val a = TvChannel("A", "g", "", listOf("http://h/a"))
        val b = TvChannel("B", "g", "", listOf("http://h/b"))
        val film = TvChannel("Peli", "Cine", "", listOf("http://h/movie/u/p/1.mkv"), film = true)
        assertTrue(s.toggleFavourite(b))
        assertTrue(s.toggleFavourite(film))
        assertTrue(s.toggleFavourite(a))
        assertFalse(s.toggleFavourite(a))
        // the provider changed the address: the favourite goes on, with the new one
        val b2 = b.copy(urls = listOf("http://h2/b"))
        val again = TvStore(app)
        assertEquals(listOf(b2, film), again.favouritesIn(listOf(a, b2)))
        s.noteWatched(a); s.noteWatched(b); s.noteWatched(a)
        assertEquals(listOf(a, b2), TvStore(app).recentIn(listOf(a, b2)))
        s.savePosition(film, 600_000, 5_400_000)
        assertEquals(600_000L, TvStore(app).position(film))
        s.savePosition(film, 5_390_000, 5_400_000)
        assertEquals("a finished film starts again", 0L, s.position(film))
        s.last = film
        assertEquals(film, TvStore(app).last)
    }

    @Test
    fun `the list of last time opens from disk`() {
        val s = TvStore(RuntimeEnvironment.getApplication())
        val l = (1..5000).map { TvChannel("Canal $it", "g${it % 20}", "", listOf("http://h/$it", "http://j/$it"), "id$it", it % 2 == 0) }
        s.saveCache("http://h/l", l, listOf("http://g"), true)
        val c = s.loadCache("http://h/l")!!
        assertEquals(l, c.channels)
        assertEquals(listOf("http://g"), c.epgUrls)
        assertTrue(c.viaApi)
        assertNull(s.loadCache("http://h/otra"))
    }

    @Test
    fun `films and series of an Xtream account`() {
        val acc = XtreamApi.parse("http://p.tv/get.php?username=u&password=p")!!
        assertEquals(listOf("Acción"), XtreamApi.parseCategoryList("""[{"category_id":"7","category_name":"Acción"},{"category_id":"8"}]""").map { it.name })
        val films = XtreamApi.readCatalogue(
            StringReader("""[{"name":"Uno","stream_id":5,"stream_icon":"http://i/1.jpg","container_extension":"mkv","info":{"a":[1]}},{"name":"x","stream_id":"../9"}]"""),
            acc, false, "Acción", 10,
        )
        assertEquals(listOf("http://p.tv/movie/u/p/5.mkv"), films.single().urls)
        val serie = XtreamApi.readCatalogue(StringReader("""[{"name":"Serie","series_id":3,"cover":"c"}]"""), acc, true, "Acción", 10).single()
        assertEquals(listOf("xseries:3"), serie.urls)
        val eps = XtreamApi.parseEpisodes(
            """{"episodes":{"2":[{"id":"21","episode_num":1,"title":"Serie - Vuelta","container_extension":"mp4"}],"1":[{"id":"11","episode_num":1,"title":""},{"id":"12","episode_num":2,"title":"Dos","container_extension":"mkv"}]}}""",
            acc, serie,
        )
        assertEquals(listOf("Serie · 1x01", "Serie · 1x02 — Dos", "Serie · 2x01 — Vuelta"), eps.map { it.name })
        assertEquals("http://p.tv/series/u/p/12.mkv", eps[1].urls[0])
        assertTrue(XtreamApi.parseEpisodes("""{"episodes":[]}""", acc, serie).isEmpty())
        assertEquals("123", XtreamApi.liveId("http://p.tv/live/u/p/123.ts|User-Agent=a"))
        assertNull(XtreamApi.liveId("http://p.tv/a/123.ts"))
        val epg = XtreamApi.parseShortEpg("""{"epg_listings":[{"title":"Tm90aWNpYXM=","start_timestamp":"100","stop_timestamp":"200"}]}""")
        assertEquals("Noticias", epg.single().title)
    }
}
