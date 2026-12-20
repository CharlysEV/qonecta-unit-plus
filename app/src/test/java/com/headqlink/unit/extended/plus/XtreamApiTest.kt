package com.headqlink.unit.extended.plus

import android.app.Application
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.StringReader
import java.net.ServerSocket
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33], manifest = Config.NONE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class XtreamApiTest {
    private var server: ServerSocket? = null

    /** A tiny HTTP/1.0 server: [handle] gets the request target and the User-Agent, and returns (code, extra header, body). */
    private fun serve(handle: (URI, String) -> Triple<Int, String?, String>): String {
        val ss = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        server = ss
        Thread {
            while (!ss.isClosed) {
                val sock = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching {
                    sock.use { c ->
                        val r = c.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                        val target = r.readLine().split(' ')[1]
                        var ua = ""
                        while (true) {
                            val l = r.readLine() ?: break
                            if (l.isEmpty()) break
                            if (l.startsWith("User-Agent:", ignoreCase = true)) ua = l.substringAfter(':').trim()
                        }
                        val (code, header, body) = handle(URI(target), ua)
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val head = "HTTP/1.0 $code X\r\n" + (header?.let { "$it\r\n" } ?: "") +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        c.getOutputStream().apply { write(head.toByteArray(Charsets.ISO_8859_1)); write(bytes); flush() }
                    }
                }
            }
        }.apply { isDaemon = true }.start()
        return "http://127.0.0.1:${ss.localPort}"
    }

    @After
    fun stop() {
        server?.close()
    }

    @Test
    fun getPhpAndPlayerApiLinksBecomeAnAccount() {
        val a = XtreamApi.parse("http://tv.example.com:8080/get.php?username=ana&password=p%40ss&type=m3u_plus&output=ts")!!
        assertEquals("http://tv.example.com:8080", a.base)
        assertEquals("ana", a.user)
        assertEquals("p@ss", a.pass)
        assertEquals("http://tv.example.com:8080/player_api.php?username=ana&password=p%40ss&action=get_live_streams", a.api("get_live_streams"))
        assertEquals("http://tv.example.com:8080/live/ana/p%40ss/42.m3u8", a.liveUrl("42", "m3u8"))
        val b = XtreamApi.parse("https://x.example/panel/player_api.php?password=1&username=bo%20b")!!
        assertEquals("https://x.example/panel", b.base)
        assertEquals("https://x.example/panel/live/bo%20b/1/7.ts", b.liveUrl("7", "ts"))
    }

    @Test
    fun otherLinksAreNotXtream() {
        assertNull(XtreamApi.parse("https://iptv-org.github.io/iptv/countries/es.m3u"))
        assertNull(XtreamApi.parse("http://tv.example.com/get.php?type=m3u_plus"))
        assertNull(XtreamApi.parse("ftp://tv.example.com/get.php?username=a&password=b"))
        assertNull(XtreamApi.parse("no es una url"))
    }

    @Test
    fun theAccountSaysWhyItIsClosed() {
        assertTrue(XtreamApi.parseStatus("""{"user_info":{"auth":1,"status":"Active"}}""").ok)
        assertTrue(XtreamApi.parseStatus("""{"user_info":{"auth":"1","status":"Active"},"server_info":{}}""").ok)
        assertEquals("Expired", XtreamApi.parseStatus("""{"user_info":{"auth":1,"status":"Expired"}}""").detail)
        assertEquals("auth 0", XtreamApi.parseStatus("""{"user_info":{"auth":0}}""").detail)
        assertFalse(XtreamApi.parseStatus("<html>403</html>").ok)
    }

    @Test
    fun liveChannelsKeepTheirCategoryAndBothLinks() {
        val acc = XtreamApi.Account("http://s.example:80", "u", "p")
        val cats = XtreamApi.parseCategories("""[{"category_id":"3","category_name":"Deportes"},{"category_id":4,"category_name":"Cine"}]""")
        val json = """[
            {"num":1,"name":"M+ LaLiga TV HD","stream_type":"live","stream_id":101,"stream_icon":"http://i/1.png","category_id":"3"},
            {"name":"Cine 1","stream_id":"102","stream_icon":null,"category_id":4,"extra":{"a":[1,2]}},
            {"name":"Película","stream_type":"movie","stream_id":5},
            {"name":"Sin id"},
            {"name":"Raro","stream_id":"1/../2"}
        ]"""
        val (list, cut) = XtreamApi.readLiveStreams(StringReader(json), acc, cats, 100)
        assertFalse(cut)
        assertEquals(2, list.size)
        assertEquals("M+ LaLiga TV HD", list[0].name)
        assertEquals("Deportes", list[0].category)
        assertEquals("http://i/1.png", list[0].logo)
        assertEquals(listOf("http://s.example:80/live/u/p/101.m3u8", "http://s.example:80/live/u/p/101.ts"), list[0].urls)
        assertEquals("Cine", list[1].category)
        assertEquals("", list[1].logo)
        val (one, cut1) = XtreamApi.readLiveStreams(StringReader(json), acc, cats, 1)
        assertEquals(1, one.size)
        assertTrue(cut1)
    }

    /** The case from LeapTV's users: get.php answers 403, the API lets players in and redirects on the way. */
    @Test
    fun aBlockedListIsReadThroughTheApiAsVlc() {
        val agents = java.util.Collections.synchronizedList(ArrayList<String>())
        val base = serve { uri, ua ->
            agents.add(ua)
            val q = uri.rawQuery ?: ""
            when {
                uri.path == "/get.php" -> Triple(403, null, "forbidden")
                uri.path == "/old/player_api.php" -> Triple(302, "Location: /player_api.php?$q", "")
                uri.path == "/player_api.php" && q.contains("action=get_live_categories") ->
                    Triple(200, null, """[{"category_id":"1","category_name":"Fútbol"}]""")
                uri.path == "/player_api.php" && q.contains("action=get_live_streams") ->
                    Triple(200, null, """[{"name":"Canal","stream_id":9,"category_id":"1"}]""")
                uri.path == "/player_api.php" -> Triple(200, null, """{"user_info":{"auth":1,"status":"Active"}}""")
                else -> Triple(404, null, "")
            }
        }
        try {
            XtreamApi.open("$base/get.php?username=u&password=p")
            fail("get.php should be refused")
        } catch (e: XtreamApi.Failure) {
            assertEquals("HTTP 403", e.reason)
            assertFalse(e.account)
        }
        val acc = XtreamApi.parse("$base/old/get.php?username=u&password=p")!!
        val (list, _) = XtreamApi.loadLive(acc, 100)
        assertEquals(1, list.size)
        assertEquals("Fútbol", list[0].category)
        assertEquals("$base/old/live/u/p/9.m3u8", list[0].urls[0])
        assertTrue(agents.isNotEmpty())
        assertTrue(agents.all { it == XtreamApi.PLAYER_UA })
    }

    @Test
    fun aClosedAccountIsReportedAsSuch() {
        val base = serve { _, _ -> Triple(200, null, """{"user_info":{"auth":1,"status":"Expired"}}""") }
        try {
            XtreamApi.loadLive(XtreamApi.parse("$base/get.php?username=u&password=p")!!, 10)
            fail("an expired account must not load")
        } catch (e: XtreamApi.Failure) {
            assertTrue(e.account)
            assertEquals("Expired", e.reason)
        }
    }
}
