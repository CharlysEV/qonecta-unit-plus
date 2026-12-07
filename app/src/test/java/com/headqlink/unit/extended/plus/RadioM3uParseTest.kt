package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The user's own radio list (#117): extended and plain .m3u files. */
class RadioM3uParseTest {

    @Test
    fun readsNamesLogosAndGroupsFromAnExtendedList() {
        val text = "﻿#EXTM3U\r\n" +
            "#EXTINF:-1 tvg-logo=\"https://x/swr3.png\" group-title=\"Pop\",SWR3\r\n" +
            "https://liveradio.swr.de/sw282p3/swr3/play.mp3\r\n" +
            "#EXTINF:-1,Bayern 3\r\n" +
            "#EXTVLCOPT:network-caching=1000\r\n" +
            "http://streams.br.de/bayern3_2.m3u\r\n"
        val list = PlusRadioController.parseM3u(text)
        assertEquals(2, list.size)
        assertEquals("SWR3", list[0].name)
        assertEquals("https://liveradio.swr.de/sw282p3/swr3/play.mp3", list[0].url)
        assertEquals("https://x/swr3.png", list[0].favicon)
        assertEquals("Pop", list[0].tags)
        assertEquals("Bayern 3", list[1].name)
        assertEquals("M3U", list[1].tags)
    }

    @Test
    fun aPlainListUsesTheFileNameAndSkipsRepeats() {
        val text = "https://a.example/stream/radio1.mp3\nhttps://a.example/stream/radio1.mp3\nnot a url\nhttps://b.example/live?id=3\n"
        val list = PlusRadioController.parseM3u(text)
        assertEquals(listOf("radio1.mp3", "live"), list.map { it.name })
    }

    @Test
    fun anEmptyOrBrokenListGivesNoStations() {
        assertTrue(PlusRadioController.parseM3u("").isEmpty())
        assertTrue(PlusRadioController.parseM3u("<html>404</html>").isEmpty())
    }
}
