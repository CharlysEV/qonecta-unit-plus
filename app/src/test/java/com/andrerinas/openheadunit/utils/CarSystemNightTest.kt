package com.andrerinas.openheadunit.utils

import android.content.res.Configuration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarSystemNightTest {

    @Test
    fun nightBitMeansNight() {
        assertTrue(CarSystemNight.isNight(Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_YES))
    }

    @Test
    fun dayOrUndefinedIsNotNight() {
        assertFalse(CarSystemNight.isNight(Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_NO))
        assertFalse(CarSystemNight.isNight(Configuration.UI_MODE_TYPE_CAR or Configuration.UI_MODE_NIGHT_UNDEFINED))
    }
}
