package com.headqlink.unit.extended.plus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** #144: Prime Video opened a blank page when a film tried to open the app. */
    @Test
    fun primeVideoIsRecognisedOnItsSiteAndInsideAmazon() {
        assertTrue(StreamingUserAgent.isPrimeVideo("https://www.primevideo.com/-/es/detail/0ABC"))
        assertTrue(StreamingUserAgent.isPrimeVideo("https://primevideo.com/"))
        assertTrue(StreamingUserAgent.isPrimeVideo("https://www.amazon.es/gp/video/detail/B0ABC"))
        assertTrue(StreamingUserAgent.isPrimeVideo("https://www.amazon.co.uk/gp/video/storefront"))
        assertFalse(StreamingUserAgent.isPrimeVideo("https://www.amazon.es/dp/B0ABC"))
        assertFalse(StreamingUserAgent.isPrimeVideo("https://primevideo.com.evil.example/"))
        assertFalse(StreamingUserAgent.isPrimeVideo("https://www.amazon.evil.example.com/gp/video/"))
        assertEquals(StreamingUserAgent.FIREFOX_WINDOWS, StreamingUserAgent.forUrl("https://www.primevideo.com/"))
    }

    @Test
    fun netflixAndPrimeVideoOpenAsAComputerInTheNormalBrowser() {
        assertTrue(StreamingUserAgent.wantsDesktop("https://www.netflix.com/es/login"))
        assertTrue(StreamingUserAgent.wantsDesktop("https://netflix.com/watch/80100172"))
        assertTrue(StreamingUserAgent.wantsDesktop("https://www.primevideo.com/"))
        assertFalse(StreamingUserAgent.wantsDesktop("https://netflix.com.evil.example/"))
        assertFalse(StreamingUserAgent.wantsDesktop("https://www.youtube.com/"))
        assertFalse(StreamingUserAgent.wantsDesktop(null))
    }

    @Test
    fun linksToAppsFollowTheirWebPageOrNothing() {
        assertEquals(
            "https://www.primevideo.com/detail/0ABC",
            StreamingUserAgent.appLinkFallback(
                "intent://detail/0ABC#Intent;scheme=aiv;package=com.amazon.avod.thirdpartyclient;" +
                    "S.browser_fallback_url=https%3A%2F%2Fwww.primevideo.com%2Fdetail%2F0ABC;end",
            ),
        )
        assertNull(StreamingUserAgent.appLinkFallback("intent://x#Intent;scheme=aiv;package=com.amazon.avod;end"))
        assertNull(StreamingUserAgent.appLinkFallback("intent://x#Intent;S.browser_fallback_url=javascript%3Aalert(1);end"))
        assertFalse(StreamingUserAgent.isWebScheme("intent://x#Intent;end"))
        assertFalse(StreamingUserAgent.isWebScheme("aiv://detail/1"))
        assertFalse(StreamingUserAgent.isWebScheme("market://details?id=x"))
        assertTrue(StreamingUserAgent.isWebScheme("https://www.primevideo.com/"))
        assertTrue(StreamingUserAgent.isWebScheme("about:blank"))
    }
}
