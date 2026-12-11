package com.headqlink.unit.companion.widget

import com.headqlink.unit.companion.widget.CompanionWidgetViews.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLinesTest {

    @Test
    fun withTheCarOrdersRowEachLineOfTheMiddleTakesOneLine() {
        // Title + detail + the highlighted third line: three lines is all the room there is.
        assertEquals(1, CompanionWidgetViews.titleLines(Size.WIDE_CAR))
        assertEquals(1, CompanionWidgetViews.detailLines(Size.WIDE_CAR))
    }

    @Test
    fun theTallSizesWithoutThatRowKeepTwoLines() {
        assertEquals(2, CompanionWidgetViews.titleLines(Size.WIDE))
        assertEquals(2, CompanionWidgetViews.detailLines(Size.WIDE))
        assertEquals(2, CompanionWidgetViews.detailLines(Size.COMPACT))
        assertEquals(1, CompanionWidgetViews.detailLines(Size.WIDE_SHORT))
        assertEquals(1, CompanionWidgetViews.detailLines(Size.COMPACT_SHORT))
    }

    @Test
    fun theBatteryIsNotRepeatedWhereTheHeaderAlreadyShowsIt() {
        assertTrue(CompanionWidgetViews.showsBatteryChip(Size.WIDE))
        assertTrue(CompanionWidgetViews.showsBatteryChip(Size.WIDE_CAR))
        assertFalse(CompanionWidgetViews.showsBatteryChip(Size.WIDE_SHORT))
        assertFalse(CompanionWidgetViews.showsBatteryChip(Size.COMPACT))
    }
}
