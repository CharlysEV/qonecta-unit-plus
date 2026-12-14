package com.headqlink.unit.extended.plus

import com.headqlink.unit.extended.DriverSideRailView
import com.headqlink.unit.extended.ExtendedLayoutMemory
import com.headqlink.unit.extended.ExtendedProjectionHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * #109: volver a Unit+ abre la pestaña y la página que estaban (ABRP) y la Web normal da el GPS del coche.
 * #182: un vídeo a pantalla completa en la Web ocupa toda la pantalla también con Android Auto / CarPlay.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [33], manifest = Config.NONE, application = android.app.Application::class)
class WebResumeAndGeoTest {
    @After
    fun clean() = ExtendedLayoutMemory.clear()

    @Test
    fun theTabAndThePageAreRememberedWhileTheAppLives() {
        assertNull(ExtendedLayoutMemory.panelTab)
        assertNull(ExtendedLayoutMemory.webPage)
        ExtendedLayoutMemory.panelTab = DriverSideRailView.Tab.WEB
        ExtendedLayoutMemory.webPage = "https://abetterrouteplanner.com/"
        assertEquals(DriverSideRailView.Tab.WEB, ExtendedLayoutMemory.panelTab)
        assertEquals("https://abetterrouteplanner.com/", ExtendedLayoutMemory.webPage)
        ExtendedLayoutMemory.clear()
        assertNull(ExtendedLayoutMemory.panelTab)
        assertNull(ExtendedLayoutMemory.webPage)
    }

    @Test
    fun theWebTabCanTakeTheWholeScreen() {
        assertTrue(DriverSideRailView.Tab.WEB in ExtendedProjectionHost.FULLSCREEN_TABS)
        assertTrue(DriverSideRailView.Tab.TV in ExtendedProjectionHost.FULLSCREEN_TABS)
    }

    @Test
    fun theFixIsWrittenWithDotsAndNullsForWhatTheGpsDoesNotKnow() {
        val js = WebGeoBridge.fixJs(41.3851, 2.1734, 8.5f, null, 90f, null, 1_700_000_000_000L)
        assertEquals("window.__qyGeo&&window.__qyGeo.fix(41.3851,2.1734,8.5,null,90.0,null,1700000000000)", js)
    }

    @Test
    fun theFixWithoutAccuracyStillGivesThePageANumber() {
        val js = WebGeoBridge.fixJs(-33.5, -70.25, null, 512.0, null, 13.9f, 5L)
        assertEquals("window.__qyGeo&&window.__qyGeo.fix(-33.5,-70.25,50.0,512.0,null,13.9,5)", js)
    }

    @Test
    fun theShimReplacesGeolocationThroughTheBridgeOnlyOnce() {
        val js = WebGeoBridge.GEO_SHIM_JS
        assertTrue(js.contains("if(window.__qyGeo||typeof ${WebGeoBridge.JS_NAME}==='undefined')return;"))
        assertTrue(js.contains("'geolocation'"))
        assertTrue(js.contains("${WebGeoBridge.JS_NAME}.request(id,true)"))
        assertTrue(js.contains("${WebGeoBridge.JS_NAME}.clear(id)"))
        // Balanced braces and parentheses: a typo would leave every page without a position.
        assertEquals(js.count { it == '{' }, js.count { it == '}' })
        assertEquals(js.count { it == '(' }, js.count { it == ')' })
    }
}
