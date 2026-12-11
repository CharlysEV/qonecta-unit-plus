package com.headqlink.unit.look

import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSizesTest {

    @Test
    fun sizesGoUpAndDownOneStepAndStopAtTheEnds() {
        assertEquals(115, HomeLayout.stepSize(100, up = true))
        assertEquals(90, HomeLayout.stepSize(100, up = false))
        assertEquals(200, HomeLayout.stepSize(200, up = true))
        assertEquals(60, HomeLayout.stepSize(60, up = false))
        // A value from an older list still finds its neighbours.
        assertEquals(130, HomeLayout.stepSize(120, up = true))
        assertEquals(115, HomeLayout.stepSize(120, up = false))
    }

    @Test
    fun savedSizesKeepOnlyWhatIsASize() {
        val sizes = HomeLayout.parseSizes("ring:130,files:80,hero:150,title:100,broken,x:abc,big:900")
        assertEquals(mapOf("ring" to 130, "files" to 80, "big" to 200), sizes)
        assertTrue(HomeLayout.parseSizes(null).isEmpty())
        assertTrue(HomeLayout.parseSizes("").isEmpty())
    }

    @Test
    fun onlyFixedSizesAndDistancesGrow() {
        assertEquals(150, HomeZoom.scaled(100, 1.5f, size = true))
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, HomeZoom.scaled(ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f, size = true))
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, HomeZoom.scaled(ViewGroup.LayoutParams.MATCH_PARENT, 1.5f, size = true))
        assertEquals("a weighted size stays at zero", 0, HomeZoom.scaled(0, 1.5f, size = true))
        assertEquals(21, HomeZoom.scaled(14, 1.5f, size = false))
        assertEquals("a negative margin keeps its sign", -6, HomeZoom.scaled(-4, 1.5f, size = false))
        assertEquals("a tiny size never vanishes", 1, HomeZoom.scaled(1, 0.3f, size = true))
    }

    @Test
    fun theBlocksOfTheCardKeepASavedOrderAndTakeNewOnesIn() {
        assertEquals(HomeLayout.COLUMN_KEYS, HomeLayout.order(null, HomeLayout.COLUMN_KEYS))
        assertEquals(listOf("connect", "tabs", "status", "transport"), HomeLayout.order("connect,tabs,status,transport", HomeLayout.COLUMN_KEYS))
        // Unknown keys go; the ones missing come back at the place they have by default.
        assertEquals(listOf("transport", "status", "connect", "tabs"), HomeLayout.order("transport,tabs,gone", HomeLayout.COLUMN_KEYS))
    }
}
