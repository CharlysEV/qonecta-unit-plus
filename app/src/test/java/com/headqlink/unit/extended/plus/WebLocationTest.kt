package com.headqlink.unit.extended.plus

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** #109: la Web pregunta una vez por sitio si puede usar la ubicación del coche (ABRP). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [33], manifest = Config.NONE, application = android.app.Application::class)
class WebLocationTest {
    @After
    fun clean() = WebLocation.forgetAllForTest()

    @Test
    fun theSiteIsShownWithoutWww() {
        assertEquals("abetterrouteplanner.com", WebLocation.siteOf("https://abetterrouteplanner.com/"))
        assertEquals("google.com", WebLocation.siteOf("https://www.google.com"))
    }

    @Test
    fun theAnswerIsRememberedPerSite() {
        assertNull(WebLocation.remembered("https://abetterrouteplanner.com/"))
        WebLocation.remember("https://abetterrouteplanner.com/", true)
        assertEquals(true, WebLocation.remembered("https://abetterrouteplanner.com"))
        assertNull(WebLocation.remembered("https://maps.example.com/"))
        WebLocation.remember("https://maps.example.com/", false)
        assertEquals(false, WebLocation.remembered("https://maps.example.com/"))
        WebLocation.remember("https://maps.example.com/", true)
        assertEquals(true, WebLocation.remembered("https://maps.example.com/"))
    }
}
