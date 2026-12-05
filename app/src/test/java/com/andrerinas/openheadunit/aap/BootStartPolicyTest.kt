package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BootStartPolicyTest {

    @Test
    fun `a pinned Android Auto or CarPlay favourite opens Unit+ when the car starts`() {
        assertTrue(BootStartPolicy.shouldOpenOnCarStart("aa", autoStartOnBoot = false))
        assertTrue(BootStartPolicy.shouldOpenOnCarStart("carplay", autoStartOnBoot = false))
        assertEquals("aa", BootStartPolicy.pinnedProjection("aa"))
        assertEquals("carplay", BootStartPolicy.pinnedProjection("carplay"))
    }

    @Test
    fun `without a pinned projection the app stays closed, as in Core`() {
        assertFalse(BootStartPolicy.shouldOpenOnCarStart("last", autoStartOnBoot = false))
        assertFalse(BootStartPolicy.shouldOpenOnCarStart("car", autoStartOnBoot = false))
        assertNull(BootStartPolicy.pinnedProjection("car"))
        assertNull(BootStartPolicy.pinnedProjection("last"))
    }

    @Test
    fun `the old start-on-boot switch still works on its own`() {
        assertTrue(BootStartPolicy.shouldOpenOnCarStart("last", autoStartOnBoot = true))
    }
}
