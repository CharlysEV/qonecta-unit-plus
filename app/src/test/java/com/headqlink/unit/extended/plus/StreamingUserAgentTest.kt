package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamingUserAgentTest {
    @Test
    fun netflixPagesGetFirefoxForWindows() {
        assertEquals(StreamingUserAgent.FIREFOX_WINDOWS, StreamingUserAgent.forUrl("https://www.netflix.com/browse"))
        assertEquals(StreamingUserAgent.FIREFOX_WINDOWS, StreamingUserAgent.forUrl("https://netflix.com/"))
        assertEquals(StreamingUserAgent.FIREFOX_WINDOWS, StreamingUserAgent.forUrl("https://WWW.NETFLIX.COM/watch/1"))
    }

    @Test
    fun otherSitesKeepTheirOwnIdentity() {
        assertNull(StreamingUserAgent.forUrl("https://www.youtube.com/"))
        assertNull(StreamingUserAgent.forUrl("https://notnetflix.com/"))
        assertNull(StreamingUserAgent.forUrl("https://netflix.com.evil.example/"))
        assertNull(StreamingUserAgent.forUrl("data:text/html,hola"))
        assertNull(StreamingUserAgent.forUrl(null))
    }
}
