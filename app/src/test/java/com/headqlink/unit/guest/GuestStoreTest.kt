package com.headqlink.unit.guest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuestStoreTest {
    @Test
    fun piecesForAProcessorAreRecognised() {
        assertEquals("arm64_v8a", GuestStore.splitAbi("config.arm64_v8a"))
        assertEquals("x86_64", GuestStore.splitAbi("base-x86_64"))
        assertEquals("armeabi_v7a", GuestStore.splitAbi("config.armeabi_v7a"))
    }

    @Test
    fun otherPiecesAreKept() {
        assertNull(GuestStore.splitAbi("config.xxhdpi"))
        assertNull(GuestStore.splitAbi("config.es"))
        assertNull(GuestStore.splitAbi("base-master"))
        assertNull(GuestStore.splitAbi("com.iternio.abrpapp"))
    }

    @Test
    fun `a C10 with 2,3 GB free takes the biggest app of the shop`() {
        val mb = 1_000_000L
        org.junit.Assert.assertEquals(0L, GuestStore.missing(2_292 * mb, 182 * mb, 2.5))
        org.junit.Assert.assertEquals(200 * mb, GuestStore.missing(900 * mb, 160 * mb, 2.5))
    }
}
