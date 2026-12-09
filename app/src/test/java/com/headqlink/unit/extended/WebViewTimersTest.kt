package com.headqlink.unit.extended

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #143: ocultar una pestaña no debe congelar la WebView de la pestaña que se acaba de mostrar. */
class WebViewTimersTest {
    @After
    fun clean() = WebViewTimers.resetForTest()

    @Test
    fun tvShownThenWebHiddenKeepsTimersRunning() {
        // Orden real de ExtendedShellView: primero se muestra TV, después se oculta Web.
        WebViewTimers.set("tv", true, null)
        WebViewTimers.set("web", false, null)
        assertTrue(WebViewTimers.shouldRun())
    }

    @Test
    fun webShownThenHomeAssistantHiddenKeepsTimersRunning() {
        WebViewTimers.set("web", true, null)
        WebViewTimers.set("ha", false, null)
        assertTrue(WebViewTimers.shouldRun())
    }

    @Test
    fun pausesOnlyWhenNoTabNeedsThem() {
        WebViewTimers.set("web", true, null)
        WebViewTimers.set("route", true, null)
        WebViewTimers.set("web", false, null)
        assertTrue(WebViewTimers.shouldRun())
        WebViewTimers.set("route", false, null)
        assertFalse(WebViewTimers.shouldRun())
    }
}
