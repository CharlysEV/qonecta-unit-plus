package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlusTvPlaylistParserTest {

    @Test
    fun `parses TDTChannels JSON with empty or hls format while skipping web embeds`() {
        val raw = """
            {
              "countries": [
                {
                  "name": "Spain",
                  "ambits": [
                    {
                      "name": "Generalistas",
                      "channels": [
                        {
                          "name": "La 1",
                          "logo": "https://img.example/la1.png",
                          "options": [
                            { "format": "web", "url": "https://www.rtve.es/play/" },
                            { "format": "youtube", "url": "https://youtube.com/watch?v=123" },
                            { "format": "hls", "url": "https://cdn.example/la1/master" },
                            { "format": "", "url": "https://cdn.example/la1/backup.ts" }
                          ]
                        },
                        {
                          "name": "Only Web",
                          "options": [
                            { "format": "webpage", "url": "https://example.com/live" }
                          ]
                        }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val channels = PlusTvView.parseJsonPlaylist(raw)
        assertEquals(1, channels.size)
        assertEquals("La 1", channels[0].name)
        assertEquals("Generalistas", channels[0].category)
        assertEquals("https://img.example/la1.png", channels[0].logo)
        assertEquals(
            listOf("https://cdn.example/la1/master", "https://cdn.example/la1/backup.ts"),
            channels[0].urls,
        )
    }

    @Test
    fun `parses top-level JSON array with UTF-8 BOM and iptv-org fields`() {
        val raw = "\uFEFF" + """
            [
              {
                "channel": "24 Horas",
                "group": "News",
                "tvg-logo": "https://img.example/24h.png",
                "url": "https://cdn.example/24h/index.m3u8"
              },
              {
                "title": "Sports Stream",
                "category": "Sports",
                "stream_url": "https://cdn.example/sports/live"
              }
            ]
        """.trimIndent()

        val channels = PlusTvView.parseJsonPlaylist(raw)
        assertEquals(2, channels.size)
        assertEquals("24 Horas", channels[0].name)
        assertEquals("News", channels[0].category)
        assertEquals("https://img.example/24h.png", channels[0].logo)
        assertEquals(listOf("https://cdn.example/24h/index.m3u8"), channels[0].urls)

        assertEquals("Sports Stream", channels[1].name)
        assertEquals("Sports", channels[1].category)
        assertEquals(listOf("https://cdn.example/sports/live"), channels[1].urls)
    }

    @Test
    fun `parses wrapped groups and channels JSON schemas`() {
        val wrappedChannels = """
            {
              "channels": [
                {
                  "name": "Cine Club",
                  "group-title": "Cine",
                  "urls": ["https://cdn.example/cine1.m3u8", "https://cdn.example/cine2.m3u8"]
                }
              ]
            }
        """.trimIndent()
        val res1 = PlusTvView.parseJsonPlaylist(wrappedChannels)
        assertEquals(1, res1.size)
        assertEquals("Cine Club", res1[0].name)
        assertEquals("Cine", res1[0].category)
        assertEquals(2, res1[0].urls.size)

        val grouped = """
            {
              "groups": [
                {
                  "title": "Documentales",
                  "items": [
                    {
                      "name": "Docu HD",
                      "streams": [{ "type": "hls", "url": "https://cdn.example/docu.m3u8" }]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val res2 = PlusTvView.parseTdtChannelsJson(grouped)
        assertEquals(1, res2.size)
        assertEquals("Docu HD", res2[0].name)
        assertEquals("Documentales", res2[0].category)
        assertEquals(listOf("https://cdn.example/docu.m3u8"), res2[0].urls)
    }

    @Test
    fun `parses standard M3U8 playlist and returns empty on invalid JSON`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-logo="https://img.example/a.png" group-title="General",Canal A
            https://cdn.example/a.m3u8
        """.trimIndent()
        val list = PlusTvView.parseM3uPlaylist(m3u)
        assertEquals(1, list.size)
        assertEquals("Canal A", list[0].name)
        assertEquals("General", list[0].category)
        assertEquals("https://img.example/a.png", list[0].logo)

        assertTrue(PlusTvView.parseJsonPlaylist("{broken json").isEmpty())
    }

    @Test
    fun aWorldListWithMoreThan3000ChannelsLoadsWholeAndCanBeSearched() {
        val m3u = buildString {
            append("#EXTM3U\n")
            repeat(5000) { i ->
                append("#EXTINF:-1 group-title=\"G${i % 300}\",Canal $i\n")
                append("http://panel.example/live/$i.ts\n")
            }
            append("#EXTINF:-1 group-title=\"Italia\",Rai 1 HD\nhttp://panel.example/live/rai1.ts\n")
            append("#EXTINF:-1 group-title=\"España\",Telemadrid Internacional\nhttp://panel.example/live/tm.ts\n")
        }
        val list = PlusTvView.parseM3uPlaylist(m3u)
        assertEquals(5002, list.size)
        assertTrue(PlusTvView.MAX_M3U_CHANNELS >= 20000)

        assertEquals(listOf("Rai 1 HD"), PlusTvView.filterByName(list, "rai 1").map { it.name })
        assertEquals(listOf("Telemadrid Internacional"), PlusTvView.filterByName(list, "TELEMADRÍD inter").map { it.name })
        assertEquals(list.size, PlusTvView.filterByName(list, "  ").size)
        assertTrue(PlusTvView.filterByName(list, "nada parecido").isEmpty())
    }
}
